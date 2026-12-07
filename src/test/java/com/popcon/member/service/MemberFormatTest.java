package com.popcon.member.service;

import com.popcon.member.dto.SignupForm;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** [M-01][M-03][M-05] 아이디·이메일·생년월일 형식 규칙 (가입·중복확인·아이디 찾기·이메일 변경이 같이 쓴다) */
class MemberFormatTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void 아이디는_영문_숫자_4에서_20자만_받는다() {
        assertThat(MemberFormat.loginIdError("popcorn01")).isNull();
        assertThat(MemberFormat.loginIdError("")).isEqualTo(MemberFormat.LOGIN_ID_REQUIRED_MESSAGE);
        assertThat(MemberFormat.loginIdError("a_b1")).isEqualTo(MemberFormat.LOGIN_ID_MESSAGE);
        assertThat(MemberFormat.loginIdError("abc")).isEqualTo(MemberFormat.LOGIN_ID_MESSAGE);
        assertThat(MemberFormat.loginIdError("a".repeat(21))).isEqualTo(MemberFormat.LOGIN_ID_MESSAGE);
    }

    @Test
    void 이메일은_길이를_먼저_보고_형식을_본다() {
        String over100 = "a".repeat(60) + "@" + "b".repeat(36) + ".com"; // 101자

        assertThat(MemberFormat.emailError("user@example.com")).isNull();
        assertThat(MemberFormat.emailError("")).isEqualTo(MemberFormat.EMAIL_REQUIRED_MESSAGE);
        assertThat(MemberFormat.emailError("abc")).isEqualTo(MemberFormat.EMAIL_MESSAGE);
        assertThat(MemberFormat.emailError("notanemail")).isEqualTo(MemberFormat.EMAIL_MESSAGE);
        assertThat(MemberFormat.emailError("a@b")).isEqualTo(MemberFormat.EMAIL_MESSAGE);
        assertThat(MemberFormat.emailError(over100)).isEqualTo("이메일은 100자 이내입니다.");
    }

    @Test
    void 가입_양식도_같은_이메일_규칙을_쓴다() {
        SignupForm form = new SignupForm();
        form.setEmail("a@b");
        Set<ConstraintViolation<SignupForm>> violations = validator.validateProperty(form, "email");
        assertThat(violations).extracting(ConstraintViolation::getMessage).containsExactly(MemberFormat.EMAIL_MESSAGE);

        form.setEmail("user@example.com");
        assertThat(validator.validateProperty(form, "email")).isEmpty();
    }

    @Test
    void 생년월일은_1900년_이전과_미래와_만_14세_미만을_막는다() {
        assertThat(MemberFormat.birthDateError(LocalDate.of(1995, 1, 1), TODAY)).isNull();
        assertThat(MemberFormat.birthDateError(LocalDate.of(1900, 1, 1), TODAY)).isNull();
        assertThat(MemberFormat.birthDateError(LocalDate.of(1800, 1, 1), TODAY)).isEqualTo(MemberFormat.BIRTH_DATE_MESSAGE);
        assertThat(MemberFormat.birthDateError(LocalDate.of(1899, 12, 31), TODAY)).isEqualTo(MemberFormat.BIRTH_DATE_MESSAGE);
        assertThat(MemberFormat.birthDateError(TODAY.plusDays(1), TODAY)).isEqualTo(MemberFormat.BIRTH_DATE_MESSAGE);
        assertThat(MemberFormat.birthDateError(TODAY.minusYears(14).plusDays(1), TODAY))
                .isEqualTo("만 14세 이상만 가입할 수 있습니다.");
        assertThat(MemberFormat.birthDateError(TODAY.minusYears(14), TODAY)).isNull();
        assertThat(MemberFormat.birthDateError(null, TODAY)).isNull();
    }
}
