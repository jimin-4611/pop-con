package com.popcon.notification.dto;

import com.popcon.notification.domain.Notification;

import java.time.LocalDateTime;

/** [N-01] 알림함 한 줄 (엔티티를 그대로 내보내지 않는다) */
public record NotificationResponse(long id, String type, String title, String body, String linkUrl, boolean read,
                                   LocalDateTime createdAt) {

    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(n.getNotificationId(), n.getType(), n.getTitle(), n.getBody(), n.getLinkUrl(),
                n.isRead(), n.getCreatedAt());
    }
}
