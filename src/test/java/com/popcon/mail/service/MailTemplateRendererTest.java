package com.popcon.mail.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [N-04][M-10] React로 만든 메일 템플릿에 값을 채우는지 확인 */
class MailTemplateRendererTest {

    private final MailTemplateRenderer renderer = new MailTemplateRenderer();

    @Test
    void 가입_인증_메일에_값을_이스케이프해서_채운다() {
        String html = renderer.render("mail/signup-verify", Map.of(
                "nickname", "<팝콘>",
                "link", "http://localhost:8080/verify-email?token=abc&x=1",
                "minutes", 30));

        assertThat(html).doesNotContain("{{");
        assertThat(html).contains("<b>&lt;팝콘&gt;</b>");
        assertThat(html).contains("href=\"http://localhost:8080/verify-email?token=abc&amp;x=1\"");
        assertThat(html).contains("링크는 30분 동안만");
    }

    @Test
    void 값이_빠지면_예외() {
        assertThatThrownBy(() -> renderer.render("mail/signup-verify", Map.of("nickname", "a", "link", "b")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("{{minutes}}");
    }

    @Test
    void 없는_템플릿이면_예외() {
        assertThatThrownBy(() -> renderer.render("mail/none", Map.of()))
                .isInstanceOf(IllegalStateException.class);
    }
}
