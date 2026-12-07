package com.popcon.notification.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.security.LoginMember;
import com.popcon.member.security.MemberSessionsRevokedEvent;
import com.popcon.notification.dto.UnreadCountResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * [N-05] 알림 배지 실시간 갱신 (SSE). 새 알림이 저장되면 그 회원의 연결에 안 읽은 수와 서버 시각을 보낸다.
 * 연결은 이 서버 메모리에만 있다. 서버가 여러 대(cluster)면 {@link NotificationRelay}가 Redis pub/sub으로
 * 모든 서버에 "이 회원 배지 갱신"을 전하고, 각 서버가 자기 연결에 보낸다. 한 대(local)면 바로 보낸다.
 * 화면은 SSE가 끊겼을 때를 대비해 느린 주기 조회도 한다 (Navbar 알림 종).
 */
@Service
public class NotificationStreamService {
    private static final Logger log = LoggerFactory.getLogger(NotificationStreamService.class);
    static final String EVENT_NAME = "unread";

    private final NotificationService notifications;
    private final ObjectProvider<NotificationRelay> relay;
    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    @Autowired
    public NotificationStreamService(NotificationService notifications, ObjectProvider<NotificationRelay> relay) {
        this.notifications = notifications;
        this.relay = relay;
    }

    /** 서버 한 대 (중계 없음) */
    public NotificationStreamService(NotificationService notifications) {
        this(notifications, new StaticListableBeanFactory().getBeanProvider(NotificationRelay.class));
    }

    /** 새 연결. 처음에 현재 안 읽은 수를 한 번 보낸다. 회원당 연결 수를 넘으면 가장 오래된 연결을 닫는다 */
    public SseEmitter connect(long memberId) {
        SseEmitter emitter = new SseEmitter(Duration.ofMinutes(Policy.NOTIFICATION_STREAM_MINUTES).toMillis());
        List<SseEmitter> list = emitters.computeIfAbsent(memberId, id -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        while (list.size() > Policy.NOTIFICATION_STREAM_MAX_PER_MEMBER) {
            SseEmitter oldest = list.remove(0);
            oldest.complete();
        }
        Runnable cleanup = () -> remove(memberId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        send(memberId, emitter, unread(memberId));
        return emitter;
    }

    /** 알림이 저장된 뒤 (원래 트랜잭션은 이미 커밋됨). @TransactionalEventListener가 아니라 @EventListener로 받는다 */
    @EventListener
    public void onCreated(NotificationCreatedEvent event) {
        publishUnread(event.memberId());
    }

    /** 읽음 처리·새 알림 뒤 그 회원의 모든 탭(다른 서버에 붙은 탭 포함) 배지를 맞춘다 */
    public void publishUnread(long memberId) {
        NotificationRelay relayed = relay.getIfAvailable();
        if (relayed != null && relayed.broadcast(memberId)) return;
        pushLocal(memberId);
    }

    /** [N-05] 중계로 받은 배지 갱신 (보낸 서버 자신도 받는다) */
    @EventListener
    public void onRelayed(NotificationRelay.UnreadChanged event) {
        pushLocal(event.memberId());
    }

    /** 이 서버에 붙은 그 회원의 연결에만 보낸다. 연결이 없으면 DB도 보지 않는다 */
    void pushLocal(long memberId) {
        List<SseEmitter> list = emitters.get(memberId);
        if (list == null || list.isEmpty()) return;
        UnreadCountResponse payload;
        try {
            payload = unread(memberId);
        } catch (RuntimeException e) {
            log.warn("[N-05] 안 읽은 알림 수 조회 실패 memberId={}", memberId, e);
            return;
        }
        for (SseEmitter emitter : list) {
            send(memberId, emitter, payload);
        }
    }

    /**
     * [N-05] 로그아웃하면 그 회원의 연결을 닫는다 (로그아웃한 브라우저가 계속 안 읽은 수를 받지 않게).
     * 연결은 세션이 아니라 회원 단위로 들고 있어, 같은 회원의 다른 기기 연결도 닫힌다.
     * 그쪽 화면(EventSource)은 곧 다시 연결하고, 세션이 살아 있으면 그대로 이어진다.
     * LogoutSuccessEvent는 Spring Security 로그아웃 필터가 보낸다 (POST /api/auth/logout, /logout).
     */
    @EventListener
    public void onLogout(LogoutSuccessEvent event) {
        if (event.getAuthentication() != null && event.getAuthentication().getPrincipal() instanceof LoginMember member) {
            disconnect(member.getMemberId());
        }
    }

    /** [N-05] 비밀번호 변경·재설정, 탈퇴, 정지 등으로 세션을 끊으면 연결도 닫는다. 끊긴 세션은 다시 연결할 때 401 */
    @EventListener
    public void onSessionsRevoked(MemberSessionsRevokedEvent event) {
        disconnect(event.memberId());
    }

    /** 이 서버에 붙은 그 회원의 연결을 모두 닫는다 */
    void disconnect(long memberId) {
        List<SseEmitter> list = emitters.remove(memberId);
        if (list == null) return;
        for (SseEmitter emitter : list) {
            try {
                emitter.complete();
            } catch (RuntimeException e) {
                log.debug("[N-05] 이미 끝난 연결 memberId={}: {}", memberId, e.toString());
            }
        }
    }

    /** 연결 유지 신호. 아무 일도 없는 연결도 프록시가 끊지 않게 주석 한 줄(":ping")을 보낸다. 화면은 이 줄을 무시한다 */
    @Scheduled(fixedRate = Policy.NOTIFICATION_STREAM_HEARTBEAT_SECONDS * 1000L,
            initialDelay = Policy.NOTIFICATION_STREAM_HEARTBEAT_SECONDS * 1000L)
    public void heartbeat() {
        emitters.forEach((memberId, list) -> {
            for (SseEmitter emitter : list) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException e) {
                    remove(memberId, emitter);
                }
            }
        });
    }

    int connectionCount(long memberId) {
        List<SseEmitter> list = emitters.get(memberId);
        return list == null ? 0 : list.size();
    }

    private UnreadCountResponse unread(long memberId) {
        return new UnreadCountResponse(notifications.countUnread(memberId), LocalDateTime.now(Policy.ZONE));
    }

    private void send(long memberId, SseEmitter emitter, UnreadCountResponse payload) {
        try {
            emitter.send(SseEmitter.event().name(EVENT_NAME).data(payload, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // 브라우저가 닫혔거나 이미 끝난 연결
            remove(memberId, emitter);
        }
    }

    private void remove(long memberId, SseEmitter emitter) {
        emitters.computeIfPresent(memberId, (id, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}
