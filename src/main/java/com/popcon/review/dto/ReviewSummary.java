package com.popcon.review.dto;

/** [C] 행사 리뷰 요약: 보이는 리뷰 수와 평균 별점 (리뷰가 없으면 평균 null) */
public record ReviewSummary(Long reviewCount, Double averageRating) {
}
