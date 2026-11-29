package com.popcon.recommend.domain;

import com.popcon.event.dto.EventCard;

import java.time.LocalDateTime;

/**
 * [R-01] 추천·취향 월드컵 후보 행사. 목록 카드(EventCard)에 점수 계산용 값(장르 ID, 시·도 코드, 승인 시각)을 더했다.
 */
public class RecommendCandidate extends EventCard {

    private Integer genreId;
    private String sidoCode;
    /** 승인 시각. 발견 슬롯(R-05)의 "새로 열린 행사" 판단에 쓴다 */
    private LocalDateTime approvedAt;
    /** 코스 추천(R-06)에서만 채운다: 기준 행사 장소에서의 직선 거리 (m) */
    private Double distanceMeters;

    public Integer getGenreId() { return genreId; }
    public void setGenreId(Integer genreId) { this.genreId = genreId; }
    public String getSidoCode() { return sidoCode; }
    public void setSidoCode(String sidoCode) { this.sidoCode = sidoCode; }
    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }
    public Double getDistanceMeters() { return distanceMeters; }
    public void setDistanceMeters(Double distanceMeters) { this.distanceMeters = distanceMeters; }
}
