package com.popcon.recommend.service;

import com.popcon.recommend.mapper.PreferenceMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [R-02] 관심사 고르기 */
class PreferenceServiceTest {

    private PreferenceMapper mapper;
    private PreferenceService service;

    @BeforeEach
    void setUp() {
        mapper = mock(PreferenceMapper.class);
        service = new PreferenceService(mapper);
    }

    @Test
    void 중복과_대소문자를_정리해_종류별로_바꿔_저장한다() {
        when(mapper.countSido(List.of("11", "26"))).thenReturn(2);

        service.update(1L, List.of("performance", "POPUP", "Performance", " "), List.of("11", "26", "11"));

        verify(mapper).deleteByMember(1L, "CATEGORY");
        verify(mapper).deleteByMember(1L, "REGION");
        verify(mapper).insertValues(1L, "CATEGORY", List.of("PERFORMANCE", "POPUP"));
        verify(mapper).insertValues(1L, "REGION", List.of("11", "26"));
    }

    @Test
    void 빈_목록이면_지우기만_한다() {
        service.update(1L, List.of(), null);

        verify(mapper).deleteByMember(1L, "CATEGORY");
        verify(mapper, never()).insertValues(anyLong(), anyString(), any());
    }

    @Test
    void 모르는_카테고리나_지역은_거절() {
        RecommendException bad = catchThrowableOfType(RecommendException.class,
                () -> service.update(1L, List.of("CONCERT"), List.of()));
        assertThat(bad.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        when(mapper.countSido(List.of("99"))).thenReturn(0);
        RecommendException region = catchThrowableOfType(RecommendException.class,
                () -> service.update(1L, List.of(), List.of("99")));
        assertThat(region.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(mapper, never()).deleteByMember(anyLong(), anyString());
    }

    @Test
    void 지역은_최대_개수까지() {
        RecommendException e = catchThrowableOfType(RecommendException.class,
                () -> service.update(1L, List.of(), List.of("11", "26", "27", "28", "29", "30")));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 처음_조회하면_아직_고르지_않음과_선택지를_준다() {
        var view = service.get(1L);

        assertThat(view.configured()).isFalse();
        assertThat(view.categoryOptions()).hasSize(6);
        assertThat(view.categoryOptions().get(0).code()).isEqualTo("PERFORMANCE");
    }
}
