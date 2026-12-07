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

    /**
     * [T-10] 취소 수수료 안내가 지금 정책과 맞아야 한다. "당일 취소는 무료"라고만 쓰면 다른 날은 수수료가 있는 것처럼 읽힌다.
     * 수수료율이 바뀌면 이 테스트가 깨지므로 안내서 문장도 함께 고친다.
     */
    @Test
    void 취소_수수료_안내가_정책과_맞다() {
        String text = new SiteGuide().text();

        assertThat(Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY).isZero();
        assertThat(text)
                .contains("지금은 취소 수수료가 없다")
                .contains("수수료율 0%")
                .doesNotContain("예매 당일 취소는 수수료가 없다");
    }
}
