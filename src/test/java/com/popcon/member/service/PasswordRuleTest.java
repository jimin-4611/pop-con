package com.popcon.member.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** [M-01][M-03][M-05] 비밀번호 규칙 */
class PasswordRuleTest {

    @Test
    void 영문_숫자_특수문자_중_2종_8자_이상이면_통과한다() {
        assertThat(PasswordRule.isStrong("popcorn12")).isTrue();
        assertThat(PasswordRule.isStrong("popcorn!")).isTrue();
        assertThat(PasswordRule.isStrong("popcorns")).isFalse();
        assertThat(PasswordRule.isStrong("pop12")).isFalse();
        assertThat(PasswordRule.isStrong(null)).isFalse();
        assertThat(PasswordRule.messageFor("pop12")).isEqualTo(PasswordRule.MESSAGE);
    }

    @Test
    void 영문_64자는_72바이트_이하라_통과한다() {
        String ascii64 = "a".repeat(63) + "1";

        assertThat(PasswordRule.isStrong(ascii64)).isTrue();
    }

    @Test
    void UTF8_72바이트를_넘으면_글자_수가_맞아도_거절하고_이유를_알려_준다() {
        String exactly72 = "가".repeat(23) + "1!a"; // 23×3 + 3 = 72바이트
        String over72 = "가".repeat(24) + "1!"; // 24×3 + 2 = 74바이트

        assertThat(PasswordRule.isStrong(exactly72)).isTrue();
        assertThat(PasswordRule.isStrong(over72)).isFalse();
        assertThat(PasswordRule.messageFor(over72)).isEqualTo(PasswordRule.TOO_LONG_MESSAGE);
    }

    @Test
    void 영문_숫자를_섞은_65자는_글자_수_안내를_준다() {
        String ascii65 = "a1" + "x".repeat(63);

        assertThat(PasswordRule.isStrong(ascii65)).isFalse();
        assertThat(PasswordRule.messageFor(ascii65)).isEqualTo("비밀번호는 8~64자입니다.");
    }
}
