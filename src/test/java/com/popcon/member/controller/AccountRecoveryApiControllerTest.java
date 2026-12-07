package com.popcon.member.controller;

import com.popcon.member.controller.AccountRecoveryApiController.FindIdRequest;
import com.popcon.member.controller.AccountRecoveryApiController.ResetConfirmRequest;
import com.popcon.member.controller.AccountRecoveryApiController.ResetRequest;
import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.service.AccountRecoveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** [M-03] 아이디 찾기·재설정 요청의 입력 검사 */
class AccountRecoveryApiControllerTest {

    private AccountRecoveryService recoveryService;
    private ClientIpLimiter ipLimiter;
    private AccountRecoveryApiController controller;

    @BeforeEach
    void setUp() {
        recoveryService = mock(AccountRecoveryService.class);
        ipLimiter = mock(ClientIpLimiter.class);
        when(ipLimiter.tryAcquireRecovery(any())).thenReturn(true);
        controller = new AccountRecoveryApiController(recoveryService, ipLimiter);
    }

    @Test
    void 아이디_찾기에_이메일_형식이_아니면_400이고_메일을_보내지_않는다() {
        ResponseEntity<Map<String, String>> res = controller.findId(new FindIdRequest("abc"), new MockHttpServletRequest());

        assertThat(res.getStatusCode().value()).isEqualTo(400);
        assertThat(res.getBody()).containsEntry("message", "이메일 형식이 아닙니다.");
        verify(recoveryService, never()).sendLoginIdMail(anyString());
        verifyNoInteractions(ipLimiter); // 형식 오류는 요청 횟수 제한에 세지 않는다
    }

    @Test
    void 아이디_찾기에_올바른_이메일이면_같은_안내를_준다() {
        ResponseEntity<Map<String, String>> res =
                controller.findId(new FindIdRequest(" user@example.com "), new MockHttpServletRequest());

        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody()).containsEntry("message", AccountRecoveryService.REQUEST_ACCEPTED_MESSAGE);
        verify(recoveryService).sendLoginIdMail(" user@example.com ");
    }

    @Test
    void 재설정_요청도_이메일_형식을_본다() {
        ResponseEntity<Map<String, String>> res =
                controller.requestReset(new ResetRequest("popcorn01", "abc"), new MockHttpServletRequest());

        assertThat(res.getStatusCode().value()).isEqualTo(400);
        verify(recoveryService, never()).sendPasswordResetMail(anyString(), anyString());
    }

    @Test
    void 재설정_확정에_빈_본문이면_빠진_값을_알린다() {
        ResponseEntity<Map<String, String>> noToken = controller.confirm(new ResetConfirmRequest(null, null, null));
        assertThat(noToken.getStatusCode().value()).isEqualTo(400);
        assertThat(noToken.getBody().get("message")).contains("링크");

        ResponseEntity<Map<String, String>> noPassword =
                controller.confirm(new ResetConfirmRequest("b".repeat(64), null, null));
        assertThat(noPassword.getBody()).containsEntry("message", "새 비밀번호를 입력하세요.");

        ResponseEntity<Map<String, String>> noConfirm =
                controller.confirm(new ResetConfirmRequest("b".repeat(64), "popcorn12!", ""));
        assertThat(noConfirm.getBody()).containsEntry("message", "새 비밀번호 확인을 입력하세요.");

        ResponseEntity<Map<String, String>> mismatch =
                controller.confirm(new ResetConfirmRequest("b".repeat(64), "popcorn12!", "popcorn12?"));
        assertThat(mismatch.getBody()).containsEntry("message", "비밀번호가 서로 다릅니다.");

        verify(recoveryService, never()).resetPassword(any(), any());
    }
}
