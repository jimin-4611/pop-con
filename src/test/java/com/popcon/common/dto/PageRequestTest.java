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
}
