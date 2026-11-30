package com.popcon.event.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 행사 카드 JSON (React 목록·검색·캘린더용).
 * 수집 데이터에 없는 값은 null로 두고, 화면은 null이면 그 항목을 숨긴다.
 */
public record EventSummaryResponse(
        Long id,
        String title,
        String category,
        String categoryLabel,
        String genreName,
        String saleType,
        String posterUrl,
        LocalDate startDate,
        LocalDate endDate,
        String periodLabel,
        Integer minPrice,
        Integer maxPrice,
        String priceLabel,
        String venueName,
        String venueAddress,
        BigDecimal lat,
        BigDecimal lng,
        String sidoName,
        String sigunguName,
        long viewCount,
        int wishCount,
        String badge,
        /** [P][T] 예매 시작·종료 (예매가 없는 행사는 null) */
        LocalDateTime bookingOpensAt,
        LocalDateTime bookingClosesAt
) {
    public static EventSummaryResponse from(EventCard c) {
        return new EventSummaryResponse(
                c.getEventId(),
                c.getTitle(),
                c.getCategory() == null ? null : c.getCategory().name(),
                c.getCategory() == null ? null : c.getCategory().getLabel(),
                c.getGenreName(),
                c.getSaleType(),
                blankToNull(c.getPosterUrl()),
                c.getStartDate(),
                c.getEndDate(),
                c.getPeriodLabel(),
                c.getMinPrice(),
                c.getMaxPrice(),
                priceOrNull(c.getMinPrice(), c.getPriceText(), c.getPriceLabel()),
                blankToNull(c.getVenueName()),
                blankToNull(c.getVenueAddress()),
                c.getVenueLat(),
                c.getVenueLng(),
                blankToNull(c.getSidoName()),
                blankToNull(c.getSigunguName()),
                c.getViewCount(),
                c.getWishCount(),
                blankToNull(c.getBadge()),
                c.getBookingOpensAt(),
                c.getBookingClosesAt());
    }

    /** 최저가도 원문 가격도 없으면 null (화면에서 가격 숨김) */
    static String priceOrNull(Integer minPrice, String priceText, String label) {
        return minPrice == null && blankToNull(priceText) == null ? null : label;
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
