package com.popcon.notification.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.dto.UnreadCountResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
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
 * 연결은 이 서버 메모리에만 있다. 서버가 여러 대(cluster)면 다른 서버에서 저장된 알림은 여기로 오지 않으므로
 * 화면은 SSE와 함께 느린 주기 조회도 한다 (Navbar 알림 종).
 * TODO(확인 필요): 여러 대 서버에서 즉시 전달이 필요하면 Redis pub/sub으로 NotificationCreatedEvent를 나눈다.
 */
@Service
public class NotificationStreamService {
    private static final Logger log = LoggerFactory.getLogger(NotificationStreamService.class);
    static final String EVENT_NAME = "unread";

    private final NotificationService notifications;
    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public NotificationStreamService(NotificationService notifications) {
        this.notifications = notifications;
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
        List<SseEmitter> list = emitters.get(event.memberId());
        if (list == null || list.isEmpty()) return;
        UnreadCountResponse payload;
        try {
            payload = unread(event.memberId());
        } catch (RuntimeException e) {
            log.warn("[N-05] 안 읽은 알림 수 조회 실패 memberId={}", event.memberId(), e);
            return;
        }
        for (SseEmitter emitter : list) {
            send(event.memberId(), emitter, payload);
        }
    }

    /** 읽음 처리 뒤 같은 회원의 다른 탭 배지도 맞춘다 */
    public void publishUnread(long memberId) {
        List<SseEmitter> list = emitters.get(memberId);
        if (list == null || list.isEmpty()) return;
        UnreadCountResponse payload = unread(memberId);
        for (SseEmitter emitter : list) {
            send(memberId, emitter, payload);
        }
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
