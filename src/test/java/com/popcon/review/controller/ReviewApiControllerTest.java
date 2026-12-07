package com.popcon.review.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.review.service.ReviewException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [C] 별점은 정수만 받는다 (3.5를 3으로 잘라 저장하지 않는다) */
class ReviewApiControllerTest {

    @Test
    void 정수_별점은_그대로_소수_별점은_400() {
        assertThat(ReviewApiController.wholeRating(new BigDecimal("4"))).isEqualTo(4);
        assertThat(ReviewApiController.wholeRating(new BigDecimal("5.0"))).isEqualTo(5);
        assertThat(ReviewApiController.wholeRating(null)).isNull();

        assertThatThrownBy(() -> ReviewApiController.wholeRating(new BigDecimal("3.5")))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> ReviewApiController.wholeRating(new BigDecimal("1e20")))
                .isInstanceOf(ReviewException.class);
    }

    /** [BBB-8] 리뷰 목록 기본 크기는 10. 잘못된 size도 10, 큰 size는 공통 상한 */
    @Test
    void 리뷰_목록_크기는_기본_10_잘못된_값도_10_큰_값은_상한() {
        assertThat(ReviewApiController.reviewPage(1, 0).getSize()).isEqualTo(10);
        assertThat(ReviewApiController.reviewPage(1, -1).getSize()).isEqualTo(10);
        assertThat(ReviewApiController.reviewPage(1, 5).getSize()).isEqualTo(5);
        assertThat(ReviewApiController.reviewPage(1, 100000).getSize()).isEqualTo(PageRequest.MAX_SIZE);
        assertThat(ReviewApiController.reviewPage(0, 10).getPage()).isEqualTo(1);
    }
}
