package com.popcon.event.controller;

import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventSearchCondition;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [C][S] 행사 조회 파라미터: 잘못된 값은 500이나 조용한 무시 대신 400 */
class EventQueryParamsTest {

    @Test
    void 부호_붙은_연도나_너무_큰_연도는_400() {
        // LocalDate·YearMonth는 받아들이지만 MySQL DATE가 거부해 500이 나던 값들
        assertBadRequest(() -> EventQueryParams.month("-2026-01", "month"));
        assertBadRequest(() -> EventQueryParams.month("-0001-01", "month"));
        assertBadRequest(() -> EventQueryParams.date("-2026-01-01", "date"));
        assertBadRequest(() -> EventQueryParams.date("+12026-01-01", "date"));
        assertBadRequest(() -> EventQueryParams.date(LocalDate.parse("-2026-01-01"), "dateFrom"));
        assertBadRequest(() -> EventQueryParams.date(LocalDate.parse("+12026-01-01"), "dateTo"));
        // 형식이 틀린 값도 그대로 400
        assertBadRequest(() -> EventQueryParams.month("2026-13", "month"));
        assertBadRequest(() -> EventQueryParams.date("2026-02-30", "date"));

        assertThat(EventQueryParams.month("2026-12", "month")).isEqualTo(YearMonth.of(2026, 12));
        assertThat(EventQueryParams.date("9999-12-31", "date")).isEqualTo(LocalDate.of(9999, 12, 31));
        assertThat(EventQueryParams.date((LocalDate) null, "dateFrom")).isNull();
    }

    @Test
    void 시작일이_종료일보다_늦으면_400() {
        assertBadRequest(() -> EventQueryParams.range(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 1, 1)));
        EventQueryParams.range(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 1));
        EventQueryParams.range(null, LocalDate.of(2026, 1, 1));
    }

    @Test
    void 모르는_카테고리와_정렬은_400_빈_값은_전체와_기본_정렬() {
        assertBadRequest(() -> EventQueryParams.category("FOO"));
        assertBadRequest(() -> EventQueryParams.sort("foo"));

        assertThat(EventQueryParams.category(null)).isNull();
        assertThat(EventQueryParams.category(" ")).isNull();
        assertThat(EventQueryParams.category("popup")).isEqualTo(Category.POPUP);
        assertThat(EventQueryParams.sort(null)).isEqualTo(EventSearchCondition.Sort.LATEST);
        assertThat(EventQueryParams.sort("popular")).isEqualTo(EventSearchCondition.Sort.POPULAR);
    }

    private static void assertBadRequest(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> {
                    assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getReason()).isNotBlank();
                });
    }
}
