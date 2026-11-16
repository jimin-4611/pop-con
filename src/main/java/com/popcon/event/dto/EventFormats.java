package com.popcon.event.dto;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** 행사 목록·상세에서 같이 쓰는 표시 문자열 */
public final class EventFormats {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");
    private static final NumberFormat WON = NumberFormat.getNumberInstance(Locale.KOREA);

    private EventFormats() {
    }

    /** 최저가 0 = 무료, 가격 파싱 실패 시 원문(price_text) */
    public static String price(Integer minPrice, Integer maxPrice, String priceText) {
        if (minPrice == null) {
            return (priceText != null && !priceText.isBlank()) ? priceText : "가격 정보 없음";
        }
        if (minPrice == 0 && (maxPrice == null || maxPrice == 0)) {
            return "무료";
        }
        String min = minPrice == 0 ? "무료" : "₩" + WON.format(minPrice);
        if (maxPrice == null || maxPrice.equals(minPrice)) {
            return min;
        }
        return min + " ~ ₩" + WON.format(maxPrice);
    }

    public static String period(LocalDate start, LocalDate end) {
        if (start == null) {
            return "";
        }
        if (end == null || start.equals(end)) {
            return DATE.format(start);
        }
        return DATE.format(start) + " - " + DATE.format(end);
    }

    /** 서버 날짜 기준 상태 배지: 오픈 전 D-n / 진행 중 / 종료 */
    public static String badge(LocalDate start, LocalDate end, LocalDate today) {
        if (start == null || end == null) {
            return "";
        }
        if (today.isBefore(start)) {
            long days = ChronoUnit.DAYS.between(today, start);
            return "D-" + days;
        }
        if (today.isAfter(end)) {
            return "종료";
        }
        long left = ChronoUnit.DAYS.between(today, end);
        return left == 0 ? "오늘 마감" : (left <= 7 ? "마감 D-" + left : "진행 중");
    }
}
