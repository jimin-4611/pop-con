package com.popcon.seller.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [E-01][E-02] 입력 오류 문구의 조사 ("주소은(는)"이 그대로 나가지 않게) */
class LinkRulesTest {

    @Test
    void 받침에_맞춰_조사를_고른다() {
        assertThat(LinkRules.topic("구매 페이지 주소")).isEqualTo("구매 페이지 주소는");
        assertThat(LinkRules.topic("상품 이름")).isEqualTo("상품 이름은");
        assertThat(LinkRules.object("홈페이지 주소")).isEqualTo("홈페이지 주소를");
        assertThat(LinkRules.object("소개")).isEqualTo("소개를");
        assertThat(LinkRules.object("상품 이름")).isEqualTo("상품 이름을");
        assertThat(LinkRules.topic("URL")).isEqualTo("URL은");
    }

    @Test
    void 잘못된_주소_오류_문구에_은는이_그대로_나오지_않는다() {
        assertThatThrownBy(() -> LinkRules.requiredUrl("javascript:alert(1)", "구매 페이지 주소"))
                .hasMessage("구매 페이지 주소는 http:// 또는 https:// 로 시작하는 주소여야 해요.");
        assertThatThrownBy(() -> LinkRules.requiredUrl("  ", "구매 페이지 주소"))
                .hasMessage("구매 페이지 주소를 입력해 주세요.");
        assertThatThrownBy(() -> LinkRules.requiredText("가".repeat(11), 10, "상품 이름"))
                .hasMessage("상품 이름은 10자까지 쓸 수 있어요.");
    }
}
