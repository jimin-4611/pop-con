package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-02] 로그인 실패 기록: 잠금이 걸리는 그 실패(5번째)에서 잠겼다고 알 수 있어야 한다 */
class MemberServiceLoginFailureTest {

    private MemberMapper memberMapper;
    private MemberService service;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        service = new MemberService(memberMapper, mock(PasswordEncoder.class),
                mock(EmailVerificationService.class), mock(PartnerRequestService.class));
    }

    @Test
    void 잠금_전_실패는_잠기지_않았다고_답한다() {
        when(memberMapper.updateLoginFailure(eq("popcorn01"), any(), eq(Policy.LOGIN_MAX_FAIL), any())).thenReturn(1);
        when(memberMapper.findByLoginId("popcorn01")).thenReturn(member(4, null));

        assertThat(service.recordLoginFailure("popcorn01")).isFalse();
    }

    @Test
    void 다섯번째_실패로_잠기면_바로_잠겼다고_답한다() {
        when(memberMapper.updateLoginFailure(eq("popcorn01"), any(), eq(Policy.LOGIN_MAX_FAIL), any())).thenReturn(1);
        when(memberMapper.findByLoginId("popcorn01"))
                .thenReturn(member(5, LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.LOGIN_LOCK_MINUTES)));

        assertThat(service.recordLoginFailure("popcorn01")).isTrue();
        assertThat(MemberService.LOCKED_MESSAGE).contains(Policy.LOGIN_MAX_FAIL + "회", Policy.LOGIN_LOCK_MINUTES + "분");
    }

    @Test
    void 없는_아이디는_조회하지_않고_잠기지_않았다고_답한다() {
        when(memberMapper.updateLoginFailure(eq("nobody"), any(), anyInt(), any())).thenReturn(0);

        assertThat(service.recordLoginFailure("nobody")).isFalse();
        assertThat(service.recordLoginFailure(" ")).isFalse();
        verify(memberMapper, never()).findByLoginId(any());
    }

    private static Member member(int failCount, LocalDateTime lockedUntil) {
        Member m = new Member();
        m.setMemberId(1L);
        m.setLoginId("popcorn01");
        m.setFailCount(failCount);
        m.setLockedUntil(lockedUntil);
        return m;
    }
}
