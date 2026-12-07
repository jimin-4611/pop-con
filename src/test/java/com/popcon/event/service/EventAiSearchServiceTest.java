package com.popcon.event.service;

import com.popcon.common.dto.PageResponse;
import com.popcon.event.ai.SearchIntent;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.dto.RegionCount;
import com.popcon.event.mapper.RegionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] AI가 푼 검색 조건을 검증해서 찾는 서비스 단위 테스트 */
class EventAiSearchServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 23);

    private EventService eventService;
    private RegionMapper regionMapper;
    private EventAiSearchService service;

    @BeforeEach
    void setUp() {
        eventService = mock(EventService.class);
        regionMapper = mock(RegionMapper.class);
        service = new EventAiSearchService(eventService, regionMapper);

        RegionCount seoul = new RegionCount();
        seoul.setRegionCode("11");
        seoul.setName("서울특별시");
        when(regionMapper.findSidoWithEventCount(any())).thenReturn(List.of(seoul));
        when(eventService.today()).thenReturn(TODAY);
        when(eventService.search(any())).thenAnswer(call ->
                new PageResponse<>(List.of(), 1, call.getArgument(0, EventSearchCondition.class)));
    }

    @Test
    void 조건이_없으면_질문_전체로_키워드_검색한다() {
        EventAiSearchService.Result result = service.search(null, "침착맨 팝업", 1, 12);

        assertThat(result.aiApplied()).isFalse();
        assertThat(result.condition().getKeyword()).isEqualTo("침착맨 팝업");
        verify(regionMapper, never()).findSidoWithEventCount(any());
    }

    @Test
    void 모델이_푼_조건이_검색_조건으로_들어간다() {
        when(regionMapper.findSigunguCodeByName("11", "성동구")).thenReturn("11200");

        EventAiSearchService.Result result = service.search(new SearchIntent(
                "EXHIBITION", "", "", "11", "성동구", "", "2026-11-28", "2026-11-29", 0, "POPULAR", "이번 주말 성동구 무료 전시"),
                "이번 주말 성수 무료 전시", 1, 12);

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
        EventSearchCondition c = service.search(new SearchIntent(
                "DROP TABLE", "지브리", "", "99", "성동구", "", "내일", "2020-01-01", -1, "RANDOM", "요약"),
                "지브리", 1, 12).condition();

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
    void 시도_조건이_없으면_시도_목록을_읽지_않는다() {
        service.search(new SearchIntent("POPUP", "", "", "", "", "", "", "", -1, "POPULAR", "팝업"), "팝업", 1, 12);

        verify(regionMapper, never()).findSidoWithEventCount(any());
    }

    @Test
    void 가격_조건_때문에_0건이면_가격을_빼고_다시_찾고_알린다() {
        doAnswer(call -> {
            EventSearchCondition c = call.getArgument(0, EventSearchCondition.class);
            return new PageResponse<>(List.of(), c.getMaxPrice() == null ? 5 : 0, c);
        }).when(eventService).search(any());

        EventAiSearchService.Result result = service.search(new SearchIntent(
                "POPUP", "", "", "", "", "", "", "", 0, "POPULAR", "무료 팝업"), "무료 팝업", 1, 12);

        assertThat(result.page().getTotalCount()).isEqualTo(5);
        assertThat(result.notice()).isNotNull();
        assertThat(result.filters().maxPrice()).isNull();
    }

    @Test
    void 지역_코드가_없는_지역은_장소_주소로_찾는다() {
        EventAiSearchService.Result result = service.search(new SearchIntent(
                "POPUP", "", "", "", "", "부산", "", "", -1, "POPULAR", "부산 팝업"), "부산 팝업", 1, 12);

        assertThat(result.condition().getSidoCode()).isNull();
        assertThat(result.condition().getAddressKeyword()).isEqualTo("부산");
        assertThat(result.filters().sidoName()).isEqualTo("부산");
        assertThat(result.filters().region()).isEqualTo("부산");
        assertThat(result.filters().sidoCode()).isNull();
    }

    @Test
    void 등록되지_않은_시군구는_주소로_찾는다() {
        when(regionMapper.findSigunguCodeByName("11", "도봉구")).thenReturn(null);

        EventSearchCondition c = service.search(new SearchIntent(
                "", "", "", "11", "도봉구", "", "", "", -1, "POPULAR", "도봉구 행사"), "도봉구 행사", 1, 12).condition();

        assertThat(c.getSidoCode()).isEqualTo("11");
        assertThat(c.getSigunguCode()).isNull();
        assertThat(c.getAddressKeyword()).isEqualTo("도봉구");
    }

    @Test
    void 태그_조건은_샵을_떼고_검색_조건과_화면_조건에_들어간다() {
        EventAiSearchService.Result result = service.search(new SearchIntent(
                "POPUP", "", "#데이트", "", "", "", "", "", -1, "POPULAR", "데이트 팝업"), "데이트하기 좋은 팝업", 1, 12);

        assertThat(result.condition().getTag()).isEqualTo("데이트");
        assertThat(result.condition().getKeyword()).isNull();
        assertThat(result.filters().tag()).isEqualTo("데이트");
        assertThat(result.notice()).isNull();
    }

    @Test
    void 태그_때문에_0건이면_태그를_빼고_다시_찾고_알린다() {
        doAnswer(call -> {
            EventSearchCondition c = call.getArgument(0, EventSearchCondition.class);
            return new PageResponse<>(List.of(), c.getTag() == null ? 7 : 0, c);
        }).when(eventService).search(any());

        EventAiSearchService.Result result = service.search(new SearchIntent(
                "POPUP", "", "데이트", "", "", "", "", "", -1, "POPULAR", "데이트 팝업"), "데이트 팝업", 1, 12);

        assertThat(result.page().getTotalCount()).isEqualTo(7);
        assertThat(result.notice()).contains("#데이트");
        assertThat(result.filters().tag()).isNull();
    }

    @Test
    void 태그를_빼도_0건이면_태그_조건을_그대로_둔다() {
        doAnswer(call -> new PageResponse<>(List.of(), 0, call.getArgument(0, EventSearchCondition.class)))
                .when(eventService).search(any());

        EventAiSearchService.Result result = service.search(new SearchIntent(
                "POPUP", "", "데이트", "", "", "", "", "", -1, "POPULAR", "데이트 팝업"), "데이트 팝업", 1, 12);

        assertThat(result.condition().getTag()).isEqualTo("데이트");
        assertThat(result.filters().tag()).isEqualTo("데이트");
        assertThat(result.notice()).isNull();
    }
}
