package com.popcon.assistant.ai;

import com.popcon.common.constant.Policy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [S] 사이트 안내서: 정책 숫자는 Policy에서 채우고, 없는 이름은 서버가 뜨기 전에 잡는다 */
class SiteGuideTest {

    @Test
    void 정책_이름을_Policy_값으로_채운다() {
        String text = new SiteGuide("취소는 공연 {{CANCEL_DEADLINE_HOURS}}시간 전까지").text();

        assertThat(text).isEqualTo("취소는 공연 " + Policy.CANCEL_DEADLINE_HOURS + "시간 전까지");
    }

    @Test
    void Policy에_없는_이름이면_만들지_않는다() {
        assertThatThrownBy(() -> new SiteGuide("{{NO_SUCH_POLICY}}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("NO_SUCH_POLICY");
    }

    @Test
    void 실제_안내서의_정책_이름이_모두_채워진다() {
        String text = new SiteGuide().text();

        assertThat(text).isNotBlank().doesNotContain("{{");
    }
}
