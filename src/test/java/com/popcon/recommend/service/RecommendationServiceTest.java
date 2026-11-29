package com.popcon.recommend.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.domain.Category;
import com.popcon.recommend.domain.RecommendCandidate;
import com.popcon.recommend.domain.TasteProfile;
import com.popcon.recommend.dto.RecommendationDtos.CourseResponse;
import com.popcon.recommend.dto.RecommendationDtos.RecommendationResponse;
import com.popcon.recommend.mapper.MemberTasteMapper;
import com.popcon.recommend.mapper.PreferenceMapper;
import com.popcon.recommend.mapper.PreferenceMapper.PreferenceRow;
import com.popcon.recommend.mapper.RecommendationMapper;
import com.popcon.recommend.mapper.RecommendationMapper.CourseBase;
import com.popcon.recommend.mapper.RecommendationMapper.TasteSignal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.popcon.recommend.domain.RecommendFixtures.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [R-01][R-06] 추천 서비스 */
class RecommendationServiceTest {

    private static final long MEMBER = 3L;
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);

    private RecommendationMapper mapper;
    private PreferenceMapper preferenceMapper;
    private MemberTasteMapper tasteMapper;
    private RecommendationService service;

    @BeforeEach
    void setUp() {
        mapper = mock(RecommendationMapper.class);
        preferenceMapper = mock(PreferenceMapper.class);
        tasteMapper = mock(MemberTasteMapper.class);
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T05:00:00Z"), Policy.ZONE);
        service = new RecommendationService(mapper, preferenceMapper, tasteMapper, clock);
    }

    @Test
    void 관심사_월드컵_찜_예매_관람을_합쳐_취향을_만든다() {
        when(preferenceMapper.findByMember(MEMBER)).thenReturn(List.of(
                new PreferenceRow("CATEGORY", "EXHIBITION"), new PreferenceRow("REGION", "11")));
        when(tasteMapper.findByMember(MEMBER)).thenReturn(List.of(
                new MemberTasteMapper.TasteRow("CATEGORY", "PERFORMANCE", new BigDecimal("4.000"))));
        when(mapper.findSignals(MEMBER)).thenReturn(List.of(
                new TasteSignal("WISH", "CATEGORY", "EXHIBITION", 2),
                new TasteSignal("BOOK", "CATEGORY", "PERFORMANCE", 1),
                new TasteSignal("VIEW", "GENRE", "12", 2)));

        TasteProfile profile = service.profile(MEMBER);

        assertThat(profile.category("EXHIBITION")).isEqualTo(3.0 + 2 * 2.0);
        assertThat(profile.category("PERFORMANCE")).isEqualTo(4.0 + 3.0);
        assertThat(profile.genre(12)).isEqualTo(2 * 1.5);
        assertThat(profile.region("11")).isEqualTo(2.0);
    }

    @Test
    void 추천은_오늘부터_14일_안의_행사만_찾는다() {
        RecommendCandidate c = event(1, Category.POPUP, 5, 1);
        c.setStartDate(TODAY.plusDays(3));
        c.setEndDate(TODAY.plusDays(10));
        when(mapper.findCandidates(eq(MEMBER), eq(TODAY), eq(TODAY.plusDays(14)), anyInt())).thenReturn(List.of(c));

        RecommendationResponse response = service.recommend(MEMBER, 10);

        assertThat(response.until()).isEqualTo(LocalDate.of(2026, 12, 13));
        assertThat(response.personalized()).isFalse();
        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).event().badge()).isEqualTo("D-3");
        assertThat(response.items().get(0).slot()).isEqualTo("POPULAR");
    }

    @Test
    void 장소_좌표가_없으면_코스를_만들지_않는다() {
        when(mapper.findCourseBase(5L)).thenReturn(new CourseBase(5L, "전시", "어딘가", null, null));

        CourseResponse course = service.course(5L);

        assertThat(course.available()).isFalse();
        assertThat(course.stops()).isEmpty();
        verify(mapper, never()).findNearby(anyLong(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyInt(),
                any(), any(), anyInt());
    }

    @Test
    void 반경_2km_안_행사로_가까운_순서_코스를_만든다() {
        when(mapper.findCourseBase(5L)).thenReturn(
                new CourseBase(5L, "성수 팝업", "성수", new BigDecimal("37.5446"), new BigDecimal("127.0559")));
        RecommendCandidate far = near(10, "37.5546");
        RecommendCandidate close = near(11, "37.5456");
        when(mapper.findNearby(eq(5L), anyDouble(), anyDouble(), anyDouble(), anyDouble(), eq(2000), eq(TODAY),
                eq(TODAY.plusDays(14)), anyInt())).thenReturn(List.of(far, close));

        CourseResponse course = service.course(5L);

        assertThat(course.available()).isTrue();
        assertThat(course.stops()).extracting(s -> s.event().id()).containsExactly(11L, 10L);
        assertThat(course.stops().get(0).walkMinutes()).isEqualTo(2); // 약 111m / 67m
        assertThat(course.stops().get(1).order()).isEqualTo(2);
    }

    @Test
    void 없는_행사의_코스는_404() {
        RecommendException e = catchThrowableOfType(RecommendException.class, () -> service.course(404L));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    private static RecommendCandidate near(long id, String lat) {
        RecommendCandidate c = event(id, Category.POPUP, 1, 1);
        c.setStartDate(TODAY);
        c.setEndDate(TODAY.plusDays(5));
        c.setVenueLat(new BigDecimal(lat));
        c.setVenueLng(new BigDecimal("127.0559"));
        return c;
    }
}
