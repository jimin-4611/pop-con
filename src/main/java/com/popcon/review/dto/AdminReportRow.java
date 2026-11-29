package com.popcon.review.dto;

import java.time.LocalDateTime;

/**
 * [C] 관리자 신고 목록 한 줄. 대상이 리뷰면 targetText = 리뷰 내용, 행사면 행사 제목.
 * targetEventId: 행사 상세로 가는 링크용 (리뷰 신고면 그 리뷰의 행사). pendingCount: 같은 대상의 처리 대기 신고 수.
 * 컬럼 순서 = 생성자 순서
 */
public record AdminReportRow(Long reportId, String targetType, Long targetId, String reasonCode, String detail,
                             String status, String reporterNickname, LocalDateTime createdAt,
                             LocalDateTime handledAt, String handledByNickname,
                             Long targetEventId, String eventTitle, String targetText, String targetStatus,
                             String targetAuthorNickname, Long pendingCount) {
}
