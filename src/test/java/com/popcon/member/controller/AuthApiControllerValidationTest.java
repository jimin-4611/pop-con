package com.popcon.member.controller;

import com.popcon.member.config.SocialLoginRegistrations;
import com.popcon.member.controller.AuthApiController.LoginRequest;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.security.SocialLoginSession;
import com.popcon.member.service.EmailVerificationService;
import com.popcon.member.service.MemberService;
import com.popcon.member.service.PartnerRequestService;
import com.popcon.member.service.SocialLoginService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-01] 중복확인 형식 검사, [M-02] 잠기는 실패에서 바로 잠금 안내 */
class AuthApiControllerValidationTest {

    private MemberService memberService;
    private AuthenticationManager authenticationManager;
    private AuthApiController controller;

    @BeforeEach
    void setUp() throws Exception {
        memberService = mock(MemberService.class);
        authenticationManager = mock(AuthenticationManager.class);
        AuthenticationConfiguration config = mock(AuthenticationConfiguration.class);
        when(config.getAuthenticationManager()).thenReturn(authenticationManager);
        controller = new AuthApiController(config, memberService, mock(MemberMapper.class),
                mock(EmailVerificationService.class), mock(PartnerRequestService.class),
                mock(SocialLoginRegistrations.class), mock(SocialLoginService.class),
                mock(SocialLoginSession.class), mock(ClientIpLimiter.class));
    }

    @Test
    void 아이디_중복확인은_가입_규칙에_맞지_않으면_사용_가능이라고_하지_않는다() {
        for (String bad : new String[]{"", "a_b", "abc", null}) {
            ResponseEntity<?> res = controller.checkLoginId(bad);
            assertThat(res.getStatusCode().value()).as(String.valueOf(bad)).isEqualTo(400);
        }
        verify(memberService, never()).isLoginIdTaken(anyString());

        when(memberService.isLoginIdTaken("popcorn01")).thenReturn(false);
        ResponseEntity<?> ok = controller.checkLoginId(" popcorn01 ");
        assertThat(ok.getStatusCode().value()).isEqualTo(200);
        assertThat(ok.getBody()).isEqualTo(Map.of("available", true));
    }

    @Test
    void 이메일_중복확인도_형식과_길이를_본다() {
        ResponseEntity<?> bad = controller.checkEmail("notanemail");
        assertThat(bad.getStatusCode().value()).isEqualTo(400);
        assertThat(bad.getBody()).isEqualTo(Map.of("message", "이메일 형식이 아닙니다."));

        ResponseEntity<?> tooLong = controller.checkEmail("a".repeat(60) + "@" + "b".repeat(36) + ".com");
        assertThat(tooLong.getBody()).isEqualTo(Map.of("message", "이메일은 100자 이내입니다."));
        verify(memberService, never()).isEmailTaken(anyString());

        when(memberService.isEmailTaken("user@example.com")).thenReturn(true);
        ResponseEntity<?> taken = controller.checkEmail("User@Example.com");
        assertThat(taken.getBody()).isEqualTo(Map.of("available", false));
    }

    @Test
    void 다섯번째_실패로_잠기면_그_응답에서_잠금을_알린다() {
        when(authenticationManager.authenticate(any())).thenThrow(new BadCredentialsException("bad"));
        when(memberService.recordLoginFailure("popcorn01")).thenReturn(false, true);

        ResponseEntity<?> fourth = controller.login(new LoginRequest("popcorn01", "wrong"),
                new MockHttpServletRequest(), new MockHttpServletResponse());
        ResponseEntity<?> fifth = controller.login(new LoginRequest("popcorn01", "wrong"),
                new MockHttpServletRequest(), new MockHttpServletResponse());

        assertThat(fourth.getStatusCode().value()).isEqualTo(401);
        assertThat(fourth.getBody()).isEqualTo(Map.of("message", "아이디 또는 비밀번호가 맞지 않습니다."));
        assertThat(fifth.getStatusCode().value()).isEqualTo(401);
        assertThat(fifth.getBody()).isEqualTo(Map.of("message", MemberService.LOCKED_MESSAGE));
    }
}
