package com.popcon.common.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 공통 페이징: 아주 큰 page 값이 음수 OFFSET(SQL 오류, 500)이나 끝없는 OFFSET이 되지 않는다 */
class PageRequestTest {

    @Test
    void 아주_큰_페이지는_상한으로_보정되고_OFFSET은_음수가_되지_않는다() {
        PageRequest page = new PageRequest(40_000_000, PageRequest.MAX_SIZE);

        assertThat(page.getPage()).isEqualTo(PageRequest.MAX_PAGE);
        assertThat(page.getOffset()).isEqualTo((PageRequest.MAX_PAGE - 1) * PageRequest.MAX_SIZE).isPositive();
    }

    @Test
    void 보통_페이지는_그대로다() {
        assertThat(new PageRequest(3, 12).getOffset()).isEqualTo(24);
        assertThat(new PageRequest(0, 12).getPage()).isEqualTo(1);
    }

    @Test
    void 너무_큰_size는_최대값으로_줄이고_1보다_작으면_기본값을_쓴다() {
        assertThat(new PageRequest(1, 61).getSize()).isEqualTo(PageRequest.MAX_SIZE);
        assertThat(new PageRequest(1, 100_000).getSize()).isEqualTo(PageRequest.MAX_SIZE);
        assertThat(new PageRequest(1, 0).getSize()).isEqualTo(PageRequest.DEFAULT_SIZE);
        assertThat(new PageRequest(1, -1).getSize()).isEqualTo(PageRequest.DEFAULT_SIZE);
        assertThat(new PageRequest(1, 30).getSize()).isEqualTo(30);
    }

    @Test
    void 목록별_기본_크기를_줄_수_있다() {
        assertThat(new PageRequest(1, 0, 10).getSize()).isEqualTo(10);
        assertThat(new PageRequest(1, -1, 10).getSize()).isEqualTo(10);
        assertThat(new PageRequest(1, 100_000, 10).getSize()).isEqualTo(PageRequest.MAX_SIZE);
        assertThat(new PageRequest(1, 7, 10).getSize()).isEqualTo(7);
    }
}
