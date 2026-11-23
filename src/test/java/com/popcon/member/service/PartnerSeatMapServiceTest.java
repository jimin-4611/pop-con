package com.popcon.member.service;

import com.popcon.event.ai.SeatMapAnalysis;
import com.popcon.event.ai.SeatMapAnalyzer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 좌석 배치도 사진 분석: 모델 값 보정과 호출 제한 (Claude 호출은 mock) */
class PartnerSeatMapServiceTest {

    private SeatMapAnalyzer analyzer;
    private ValueOperations<String, String> values;
    private PartnerSeatMapService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        analyzer = mock(SeatMapAnalyzer.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L);
        when(analyzer.isEnabled()).thenReturn(true);
        service = new PartnerSeatMapService(analyzer, redis);
    }

    @Test
    void 모델이_준_값은_편집기_범위로_맞춘다() {
        SeatMapAnalysis raw = new SeatMapAnalysis(
                List.of(new SeatMapAnalysis.Section("BALCONY", "  ", null, 99, 0, Arrays.asList(500, null, -3),
                        1.7, -0.2, Double.NaN, 2.0, 99_999, 50, -90, 400, true)),
                new SeatMapAnalysis.Stage(true, 0.8, 0.3, 0.2, 0.1),
                null);

        SeatMapAnalysis safe = PartnerSeatMapService.sanitize(raw);

        SeatMapAnalysis.Section s = safe.sections().get(0);
        assertThat(s.kind()).isEqualTo("SEATS");
        assertThat(s.name()).isEqualTo("구역");
        assertThat(s.gradeName()).isEqualTo("일반석");
        assertThat(s.rows()).isEqualTo(40);
        assertThat(s.seatsPerRow()).isEqualTo(1);
        assertThat(s.rowSeats()).containsExactly(120, 0, 0);
        assertThat(s.centerX()).isEqualTo(1.0);
        assertThat(s.centerY()).isEqualTo(0.0);
        assertThat(s.width()).isEqualTo(0.5);
        assertThat(s.height()).isEqualTo(1.0);
        assertThat(s.capacity()).isEqualTo(20_000);
        assertThat(s.tableSeats()).isEqualTo(12);
        assertThat(s.rotation()).isEqualTo(270);
        assertThat(s.curve()).isEqualTo(180);
        assertThat(safe.stage().left()).isLessThan(safe.stage().right());
        assertThat(safe.stage().top()).isLessThan(safe.stage().bottom());
        assertThat(safe.note()).isEmpty();
    }

    @Test
    void 지원하지_않는_사진_형식은_모델을_부르지_않는다() {
        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> service.analyze(1L, "AAAA", "image/gif"));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(analyzer, never()).analyze(anyString(), anyString());
    }

    @Test
    void 분당_호출_한도를_넘으면_막는다() {
        when(values.increment(anyString())).thenReturn(4L);

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> service.analyze(1L, "AAAA", "image/png"));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        verify(analyzer, never()).analyze(anyString(), anyString());
    }

    @Test
    void 모델_호출이_실패하면_알린다() {
        when(analyzer.analyze("AAAA", "image/png")).thenReturn(Optional.empty());

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> service.analyze(1L, "AAAA", "image/png"));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }
}
