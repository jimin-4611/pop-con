package com.popcon.notification.dto;

import java.time.LocalDateTime;

/** [N-05] 안 읽은 알림 수. serverTime은 화면의 "n분 전" 표시를 서버 시각 기준으로 맞추는 데 쓴다 (공통 규칙 1) */
public record UnreadCountResponse(long count, LocalDateTime serverTime) {
}
