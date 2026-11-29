package com.popcon.notification.dto;

import com.popcon.common.dto.PageResponse;

import java.time.LocalDateTime;

/** [N-01] 알림함 한 페이지 + 안 읽은 수 + 서버 시각 */
public record NotificationPageResponse(PageResponse<NotificationResponse> page, long unreadCount,
                                       LocalDateTime serverTime) {
}
