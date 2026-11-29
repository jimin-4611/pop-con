package com.popcon.notification.service;

/**
 * [N] 알림이 DB에 저장된 뒤 발행된다. 원래 일의 트랜잭션은 이미 커밋된 상태다.
 * 실시간 전송(SSE·WebSocket)은 이 이벤트를 {@code @EventListener}로 받아서 한다.
 * 트랜잭션 밖에서 발행되므로 {@code @TransactionalEventListener}로는 받을 수 없다.
 */
public record NotificationCreatedEvent(long notificationId, long memberId, String type) {
}
