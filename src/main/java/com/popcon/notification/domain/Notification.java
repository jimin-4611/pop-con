package com.popcon.notification.domain;

import java.time.LocalDateTime;

/** notification 테이블 (N). readAt이 null이면 안 읽은 알림 */
public class Notification {

    private Long notificationId;
    private Long memberId;
    private String type;
    private String title;
    private String body;
    private String linkUrl;
    private LocalDateTime readAt;
    private LocalDateTime createdAt;

    public Notification() {
    }

    public Notification(long memberId, String type, String title, String body, String linkUrl) {
        this.memberId = memberId;
        this.type = type;
        this.title = title;
        this.body = body;
        this.linkUrl = linkUrl;
    }

    public boolean isRead() { return readAt != null; }

    public Long getNotificationId() { return notificationId; }
    public void setNotificationId(Long notificationId) { this.notificationId = notificationId; }
    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
    public String getLinkUrl() { return linkUrl; }
    public void setLinkUrl(String linkUrl) { this.linkUrl = linkUrl; }
    public LocalDateTime getReadAt() { return readAt; }
    public void setReadAt(LocalDateTime readAt) { this.readAt = readAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
