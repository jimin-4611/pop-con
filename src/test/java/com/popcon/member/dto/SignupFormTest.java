package com.popcon.member.dto;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 전화번호는 '-'를 붙여 보내도 숫자만 저장된다 (member.phone, partner_request.contact) */
class SignupFormTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void 휴대폰은_하이픈을_지우고_숫자만_남긴다() {
        SignupForm form = new SignupForm();
        form.setPhone("010-1234-5678");
        assertThat(form.getPhone()).isEqualTo("01012345678");
        assertThat(validator.validateProperty(form, "phone")).isEmpty();
    }

    @Test
    void 주최자_연락처도_숫자만_남기고_일반전화와_대표번호를_허용한다() {
        SignupForm.OrganizerApplication app = new SignupForm.OrganizerApplication();
        for (String[] c : new String[][]{
                {"010-1234-5678", "01012345678"},
                {"02-123-4567", "021234567"},
                {"031-1234-5678", "03112345678"},
                {"1588-1234", "15881234"}}) {
            app.setContact(c[0]);
            assertThat(app.getContact()).isEqualTo(c[1]);
            assertThat(validator.validateProperty(app, "contact")).as(c[0]).isEmpty();
        }
    }

    @Test
    void 너무_짧거나_긴_연락처는_거절한다() {
        SignupForm.OrganizerApplication app = new SignupForm.OrganizerApplication();
        app.setContact("123-45");
        assertThat(validator.validateProperty(app, "contact")).isNotEmpty();
        app.setContact("010-1234-56789");
        assertThat(validator.validateProperty(app, "contact")).isNotEmpty();
    }
}
