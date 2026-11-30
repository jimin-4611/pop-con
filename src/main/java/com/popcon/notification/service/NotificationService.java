package com.popcon.notification.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.notification.domain.Notification;
import com.popcon.notification.mapper.NotificationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [N] 회원 알림함. 다른 기능은 {@link #notifyAfterCommit}만 부르면 된다 (공통 규칙 9: 알림은 커밋 후에).
 * <ul>
 *   <li>트랜잭션 안에서 부르면 그 트랜잭션이 커밋된 뒤에 저장한다. 롤백되면 저장하지 않는다.</li>
 *   <li>트랜잭션 밖에서 부르면 바로 저장한다.</li>
 *   <li>커밋 후 저장은 새 트랜잭션(REQUIRES_NEW)으로 한다. 이미 끝난 트랜잭션의 연결에 쓰면 커밋되지 않기 때문이다.</li>
 *   <li>커밋 후 저장이 실패해도 원래 일은 이미 끝났으므로 예외를 던지지 않고 로그만 남긴다.</li>
 * </ul>
 * 저장되면 {@link NotificationCreatedEvent}를 발행한다 (실시간 전송용).
 *
 * <p>주의: 다른 트랜잭션의 afterCommit 콜백({@code @TransactionalEventListener(AFTER_COMMIT)} 포함) 안에서
 * 바로 부르면 Spring이 그 시점에 새로 등록한 콜백을 실행하지 않아 알림이 사라진다.
 * 그런 곳에서는 {@code @Transactional(propagation = REQUIRES_NEW)} 서비스 메서드 안에서 부른다.
 */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    static final int TITLE_MAX = 100;
    static final int BODY_MAX = 500;
    static final int LINK_MAX = 300;
    /** 여러 행 INSERT 한 문장에 넣는 알림 수 */
    static final int INSERT_CHUNK = 500;

    private final NotificationMapper mapper;
    private final TransactionTemplate newTransaction;
    private final ApplicationEventPublisher events;

    public NotificationService(NotificationMapper mapper, PlatformTransactionManager transactionManager,
                               ApplicationEventPublisher events) {
        this.mapper = mapper;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.events = events;
    }

    /**
     * 알림을 남긴다. 저장 시점은 위 설명 참고.
     *
     * @param memberId 받는 회원 ID
     * @param type     {@link com.popcon.notification.domain.NotificationType} 값
     * @param title    제목 (100자 넘으면 자른다)
     * @param body     본문, 없으면 null (500자 넘으면 자른다)
     * @param linkUrl  누르면 갈 화면 경로. "/"로 시작하는 사이트 안 경로만 (외부 주소 금지), 없으면 null
     * @throws IllegalArgumentException type·title이 비었거나 linkUrl이 사이트 안 경로가 아닐 때 (호출 쪽 버그)
     */
    public void notifyAfterCommit(long memberId, String type, String title, String body, String linkUrl) {
        Notification notification = build(memberId, type, title, body, linkUrl);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        save(notification);
                    } catch (RuntimeException e) {
                        log.error("[N] 커밋 후 알림 저장 실패 memberId={} type={}", memberId, type, e);
                    }
                }
            });
        } else {
            save(notification);
        }
    }

    /** 여러 회원에게 보낼 알림 한 건 ({@link #notifyAllAfterCommit}) */
    public record Notice(long memberId, String type, String title, String body, String linkUrl) {}

    /**
     * 여러 회원에게 한꺼번에 알림을 남긴다 (추첨 결과, 펀딩 후원자 전체 등). 저장 시점은 {@link #notifyAfterCommit}과 같다.
     * 회원마다 트랜잭션·INSERT를 따로 하지 않고, 커밋 뒤 새 트랜잭션 하나에서 {@link #INSERT_CHUNK}행씩 여러 행 INSERT 한다.
     * 받는 사람이 수천 명이어도 커밋 뒤 작업(스케줄러·요청 스레드)이 오래 붙잡히지 않게 하려는 것이다.
     *
     * @throws IllegalArgumentException 값이 잘못된 알림이 하나라도 있으면 (호출 쪽 버그, 아무것도 저장하지 않는다)
     */
    public void notifyAllAfterCommit(List<Notice> notices) {
        if (notices.isEmpty()) return;
        List<Notification> rows = notices.stream()
                .map(n -> build(n.memberId(), n.type(), n.title(), n.body(), n.linkUrl())).toList();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        saveAll(rows);
                    } catch (RuntimeException e) {
                        log.error("[N] 커밋 후 알림 묶음 저장 실패 count={} type={}", rows.size(), rows.getFirst().getType(), e);
                    }
                }
            });
        } else {
            saveAll(rows);
        }
    }

    /** 최신순 알림 목록 (공통 페이징) */
    public PageResponse<Notification> findPage(long memberId, PageRequest page) {
        List<Notification> rows = mapper.findByMember(memberId, page);
        return new PageResponse<>(rows, mapper.countByMember(memberId), page);
    }

    public long countUnread(long memberId) {
        return mapper.countUnread(memberId);
    }

    /** @return 읽음으로 바뀌었으면 true. 남의 알림·없는 알림·이미 읽은 알림이면 false */
    @Transactional
    public boolean markRead(long memberId, long notificationId) {
        return mapper.markRead(notificationId, memberId, LocalDateTime.now(Policy.ZONE)) > 0;
    }

    /** @return 읽음으로 바뀐 개수 */
    @Transactional
    public int markAllRead(long memberId) {
        return mapper.markAllRead(memberId, LocalDateTime.now(Policy.ZONE));
    }

    private void save(Notification notification) {
        newTransaction.executeWithoutResult(status -> mapper.insert(notification));
        if (notification.getNotificationId() != null) {
            events.publishEvent(new NotificationCreatedEvent(notification.getNotificationId(),
                    notification.getMemberId(), notification.getType()));
        }
    }

    private void saveAll(List<Notification> rows) {
        newTransaction.executeWithoutResult(status -> {
            for (int from = 0; from < rows.size(); from += INSERT_CHUNK) {
                mapper.insertAll(rows.subList(from, Math.min(from + INSERT_CHUNK, rows.size())));
            }
        });
        for (Notification notification : rows) {
            if (notification.getNotificationId() != null) {
                events.publishEvent(new NotificationCreatedEvent(notification.getNotificationId(),
                        notification.getMemberId(), notification.getType()));
            }
        }
    }

    static Notification build(long memberId, String type, String title, String body, String linkUrl) {
        if (type == null || type.isBlank()) throw new IllegalArgumentException("알림 유형이 비었어요.");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("알림 제목이 비었어요.");
        if (linkUrl != null && !isInternalPath(linkUrl)) {
            throw new IllegalArgumentException("알림 링크는 사이트 안 경로(/...)만 쓸 수 있어요: " + linkUrl);
        }
        return new Notification(memberId, type, cut(title.strip(), TITLE_MAX), body == null ? null : cut(body, BODY_MAX),
                linkUrl);
    }

    /** "/my/tickets"처럼 같은 사이트 경로만. "//evil.com", "/\evil.com", "https://..."는 막는다 */
    static boolean isInternalPath(String url) {
        return url.length() <= LINK_MAX && url.startsWith("/") && !url.startsWith("//") && !url.startsWith("/\\")
                && url.chars().noneMatch(c -> c < 0x20);
    }

    private static String cut(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
