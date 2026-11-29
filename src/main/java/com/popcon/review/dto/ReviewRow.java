package com.popcon.review.dto;

import java.time.LocalDateTime;

/** [C] 행사 상세의 리뷰 한 줄 (review + member). 컬럼 순서 = 생성자 순서 */
public record ReviewRow(Long reviewId, Long memberId, String nickname, Integer rating, String content,
                        Boolean verified, LocalDateTime createdAt, LocalDateTime updatedAt) {
}
