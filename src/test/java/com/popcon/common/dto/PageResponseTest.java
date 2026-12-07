package com.popcon.common.dto;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 공통 페이징 응답: 마지막 페이지를 넘은 요청도 페이지 정보가 서로 맞는다 (BBB-8, BBE-12) */
class PageResponseTest {

    @Test
    void 마지막_페이지를_넘으면_빈_목록과_마지막_번호_묶음을_준다() {
        // 1,524건, 12개씩 = 127페이지. 999999페이지 요청은 MAX_PAGE(10000)로 조회돼 비어 있다
        PageResponse<String> page = new PageResponse<>(List.of(), 1_524, new PageRequest(999_999, 12));

        assertThat(page.getPage()).isEqualTo(PageRequest.MAX_PAGE);
        assertThat(page.getTotalPages()).isEqualTo(127);
        assertThat(page.isEmpty()).isTrue();
        assertThat(page.isHasNext()).isFalse();
        assertThat(page.isHasPrev()).isTrue();
        assertThat(page.getStartPage()).isEqualTo(126);
        assertThat(page.getEndPage()).isEqualTo(127);
    }

    @Test
    void 범위_안의_페이지는_그_페이지가_속한_묶음을_준다() {
        PageResponse<String> page = new PageResponse<>(List.of("a"), 1_524, new PageRequest(7, 12));

        assertThat(page.getStartPage()).isEqualTo(6);
        assertThat(page.getEndPage()).isEqualTo(10);
        assertThat(page.isHasNext()).isTrue();
    }

    @Test
    void 결과가_없으면_1페이지_하나만_있다() {
        PageResponse<String> page = new PageResponse<>(List.of(), 0, new PageRequest(3, 12));

        assertThat(page.getTotalPages()).isEqualTo(1);
        assertThat(page.getStartPage()).isEqualTo(1);
        assertThat(page.getEndPage()).isEqualTo(1);
        assertThat(page.isHasNext()).isFalse();
    }
}
