package com.popcon.event.controller;

import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventSearchCondition;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * [C][S] 행사 조회 API의 공통 파라미터 검사. 잘못된 값은 조용히 무시하지 않고 400으로 돌려준다.
 * Java의 LocalDate·YearMonth는 "-2026-01", "+12026-01-01" 같은 부호 붙은 연도도 받지만 MySQL DATE는 거부하므로
 * 연도 범위를 여기서 먼저 막는다.
 */
public final class EventQueryParams {

    /** 받는 연도 범위. MySQL DATE(1000~9999) 안쪽에서 행사 조회에 의미 있는 범위 */
    public static final int MIN_YEAR = 1900;
    public static final int MAX_YEAR = 9999;

    private EventQueryParams() {
    }

    /** 비었으면 null(전체). 모르는 값이면 400 */
    public static Category category(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Category category = Category.fromParam(value);
        if (category == null) {
            throw badRequest("category는 " + names(Category.values()) + " 중 하나예요.");
        }
        return category;
    }

    /** 비었으면 LATEST. 모르는 값이면 400 */
    public static EventSearchCondition.Sort sort(String value) {
        if (value == null || value.isBlank()) {
            return EventSearchCondition.Sort.LATEST;
        }
        try {
            return EventSearchCondition.Sort.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw badRequest("sort는 " + names(EventSearchCondition.Sort.values()).toLowerCase(Locale.ROOT)
                    + " 중 하나예요.");
        }
    }

    /** yyyy-MM. 비었으면 null */
    public static YearMonth month(String value, String name) {
        if (value == null) {
            return null;
        }
        YearMonth month;
        try {
            month = YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            throw badRequest(name + "는 yyyy-MM 형식입니다.");
        }
        requireYear(month.getYear(), name);
        return month;
    }

    /** yyyy-MM-dd 문자열 */
    public static LocalDate date(String value, String name) {
        LocalDate date;
        try {
            date = LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw badRequest(name + "는 yyyy-MM-dd 형식입니다.");
        }
        return date(date, name);
    }

    /** 이미 바인딩된 날짜의 연도 범위만 본다. null은 그대로 */
    public static LocalDate date(LocalDate date, String name) {
        if (date != null) {
            requireYear(date.getYear(), name);
        }
        return date;
    }

    /** 시작일이 종료일보다 늦으면 400 */
    public static void range(LocalDate from, LocalDate to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw badRequest("dateFrom은 dateTo보다 늦을 수 없어요.");
        }
    }

    private static void requireYear(int year, String name) {
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw badRequest(name + "의 연도는 " + MIN_YEAR + "~" + MAX_YEAR + " 사이로 입력해 주세요.");
        }
    }

    private static String names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(Collectors.joining(", "));
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
