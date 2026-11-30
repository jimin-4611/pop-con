package com.popcon.event.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.ai.SearchIntent;
import com.popcon.event.ai.SearchIntentParser;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.dto.RegionCount;
import com.popcon.event.mapper.RegionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] 자연어 검색 서비스 단위 테스트 (Claude 호출은 mock) */
class EventAiSearchServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 23);

    private SearchIntentParser parser;
    private EventService eventService;
    private RegionMapper regionMapper;
    private ValueOperations<String, String> values;
    private EventAiSearchService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        parser = mock(SearchIntentParser.class);
        eventService = mock(EventService.class);
        regionMapper = mock(RegionMapper.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L);
        service = new EventAiSearchService(parser, eventService, regionMapper, redis, new ObjectMapper());

        RegionCount seoul = new RegionCount();
        seoul.setRegionCode("11");
        seoul.setName("서울특별시");
        when(regionMapper.findSidoWithEventCount(any())).thenReturn(List.of(seoul));
        when(eventService.today()).thenReturn(TODAY);
        when(eventService.search(any())).thenAnswer(call ->
                new PageResponse<>(List.of(), 1, call.getArgument(0, EventSearchCondition.class)));
        when(parser.isEnabled()).thenReturn(true);
    }

    /** 호출 제한을 셀 수 없으면 유료 모델을 제한 없이 부르지 않는다 (일반 키워드 검색으로 처리) */
    @Test
    void Redis_장애로_호출_제한을_확인하지_못하면_모델을_부르지_않는다() {
        when(values.increment(anyString())).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("down"));

        EventAiSearchService.Result result = service.search("이번 주말 성수 무료 전시", null, "ip", 1, 12);

        verify(parser, never()).parse(anyString(), any(), any(), any());
        assertThat(result.aiApplied()).isFalse();
        assertThat(result.condition().getKeyword()).isEqualTo("이번 주말 성수 무료 전시");
    }

    /** 시·도 목록은 행사 전체를 묶어 세는 쿼리라, AI가 꺼져 있으면 읽지 않는다 */
    @Test
    void AI가_꺼져_있으면_시도_목록을_읽지_않는다() {
        when(parser.isEnabled()).thenReturn(false);

        EventAiSearchService.Result result = service.search("전시", null, "ip", 1, 12);

        assertThat(result.aiApplied()).isFalse();
        verify(regionMapper, never()).findSidoWithEventCount(any());
    }

    @Test
    void 모델이_푼_조건이_검색_조건으로_들어간다() {
        when(regionMapper.findSigunguCodeByName("11", "성동구")).thenReturn("11200");
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(new SearchIntent(false,
                "EXHIBITION", "", "11", "성동구", "", "2026-11-28", "2026-11-29", 0, "POPULAR", "이번 주말 성동구 무료 전시")));

        EventAiSearchService.Result result = service.search("이번 주말 성수 무료 전시", null, "ip", 1, 12);

        EventSearchCondition c = result.condition();
        assertThat(result.aiApplied()).isTrue();
        assertThat(c.getCategory()).isEqualTo(Category.EXHIBITION);
        assertThat(c.getKeyword()).isNull();
        assertThat(c.getSidoCode()).isEqualTo("11");
        assertThat(c.getSigunguCode()).isEqualTo("11200");
        assertThat(c.getDateFrom()).isEqualTo(LocalDate.of(2026, 11, 28));
        assertThat(c.getDateTo()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(c.getMaxPrice()).isZero();
        assertThat(result.filters().sigunguName()).isEqualTo("성동구");
        assertThat(result.filters().sigunguCode()).isEqualTo("11200");
    }

    @Test
    void 목록에_없거나_형식이_틀린_값은_버린다() {
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(new SearchIntent(false,
                "DROP TABLE", "지브리", "99", "성동구", "", "내일", "2020-01-01", -1, "RANDOM", "요약")));

        EventSearchCondition c = service.search("지브리", null, "ip", 1, 12).condition();

        assertThat(c.getCategory()).isNull();
        assertThat(c.getKeyword()).isEqualTo("지브리");
        assertThat(c.getSidoCode()).isNull();
        assertThat(c.getSigunguCode()).isNull();
        assertThat(c.getDateFrom()).isNull();
        assertThat(c.getDateTo()).isNull();
        assertThat(c.getMaxPrice()).isNull();
        assertThat(c.getSort()).isEqualTo(EventSearchCondition.Sort.POPULAR);
        verify(regionMapper, never()).findSigunguCodeByName(anyString(), anyString());
    }

    @Test
    void 가격_조건_때문에_0건이면_가격을_빼고_다시_찾고_알린다() {
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(new SearchIntent(false,
                "POPUP", "", "", "", "", "", "", 0, "POPULAR", "무료 팝업")));
        doAnswer(call -> {
            EventSearchCondition c = call.getArgument(0, EventSearchCondition.class);
            return new PageResponse<>(List.of(), c.getMaxPrice() == null ? 5 : 0, c);
        }).when(eventService).search(any());

        EventAiSearchService.Result result = service.search("무료 팝업", null, "ip", 1, 12);

        assertThat(result.page().getTotalCount()).isEqualTo(5);
        assertThat(result.notice()).isNotNull();
        assertThat(result.filters().maxPrice()).isNull();
    }

    @Test
    void 지역_코드가_없는_지역은_장소_주소로_찾는다() {
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(new SearchIntent(false,
                "POPUP", "", "", "", "부산", "", "", -1, "POPULAR", "부산 팝업")));

        EventAiSearchService.Result result = service.search("부산 팝업", null, "ip", 1, 12);

        assertThat(result.condition().getSidoCode()).isNull();
        assertThat(result.condition().getAddressKeyword()).isEqualTo("부산");
        assertThat(result.filters().sidoName()).isEqualTo("부산");
        assertThat(result.filters().region()).isEqualTo("부산");
        assertThat(result.filters().sidoCode()).isNull();
    }

    @Test
    void 등록되지_않은_시군구는_주소로_찾는다() {
        when(regionMapper.findSigunguCodeByName("11", "도봉구")).thenReturn(null);
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(new SearchIntent(false,
                "", "", "11", "도봉구", "", "", "", -1, "POPULAR", "도봉구 행사")));

        EventSearchCondition c = service.search("도봉구 행사", null, "ip", 1, 12).condition();

        assertThat(c.getSidoCode()).isEqualTo("11");
        assertThat(c.getSigunguCode()).isNull();
        assertThat(c.getAddressKeyword()).isEqualTo("도봉구");
    }

    @Test
    void AI를_못_쓰면_질문_전체로_키워드_검색한다() {
        when(parser.isEnabled()).thenReturn(false);

        EventAiSearchService.Result result = service.search("침착맨 팝업", null, "ip", 1, 12);

        assertThat(result.aiApplied()).isFalse();
        assertThat(result.condition().getKeyword()).isEqualTo("침착맨 팝업");
        verify(parser, never()).parse(anyString(), any(), any(), any());
    }

    @Test
    void 행사_검색이_아닌_질문은_검색하지_않고_알린다() {
        when(parser.parse(anyString(), any(), eq(TODAY), any())).thenReturn(Optional.of(SearchIntent.ofOffTopic()));

        EventAiSearchService.Result result = service.search("파이썬으로 정렬 코드 짜 줘", null, "ip", 1, 12);

        assertThat(result.offTopic()).isTrue();
        assertThat(result.aiApplied()).isFalse();
        assertThat(result.page().getTotalCount()).isZero();
        verify(eventService, never()).search(any());
    }

    @Test
    void 낱자나_기호뿐인_입력은_모델을_부르지_않고_거른다() {
        for (String query : List.of("ㅋㅋㅋㅋ", "?!?!", "ㅠㅠ...", "😀😀")) {
            assertThat(service.search(query, null, "ip", 1, 12).offTopic()).as(query).isTrue();
        }
        verify(parser, never()).parse(anyString(), any(), any(), any());
        verify(eventService, never()).search(any());
    }

    @Test
    void 분당_호출_한도를_넘으면_막는다() {
        when(values.increment(anyString())).thenReturn(11L);

        assertThatThrownBy(() -> service.search("전시", null, "ip", 1, 12))
                .isInstanceOf(EventAiSearchService.TooManyRequestsException.class);
        verify(parser, never()).parse(anyString(), any(), any(), any());
    }
}
