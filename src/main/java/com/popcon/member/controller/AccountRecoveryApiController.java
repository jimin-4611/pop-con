package com.popcon.member.controller;

import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.service.AccountRecoveryService;
import com.popcon.member.service.AccountRecoveryService.ResetResult;
import com.popcon.member.service.AccountRecoveryService.TokenStatus;
import com.popcon.member.service.MemberFormat;
import com.popcon.member.service.PasswordRule;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [M-03] 아이디 찾기·비밀번호 재설정 API (/api/auth/** 비회원 공개 - SecurityConfig).
 * 메일 요청은 계정이 있든 없든 같은 답을 준다 (가입 여부 노출 방지).
 * 메일 요청 두 가지는 같은 IP에서 너무 많이 오면 429 (ClientIpLimiter - 계정이 있든 없든 요청 수로만 센다).
 * 재설정 메일의 링크는 React 화면(/popspot/index.html?resetToken=...)을 열고, 화면이 아래 POST로 바꾼다.
 */
@RestController
@RequestMapping("/api/auth")
public class AccountRecoveryApiController {

    private final AccountRecoveryService recoveryService;
    private final ClientIpLimiter ipLimiter;

    public AccountRecoveryApiController(AccountRecoveryService recoveryService, ClientIpLimiter ipLimiter) {
        this.recoveryService = recoveryService;
        this.ipLimiter = ipLimiter;
    }

    public record FindIdRequest(String email) {
    }

    public record ResetRequest(String loginId, String email) {
    }

    public record TokenRequest(String token) {
    }

    public record ResetConfirmRequest(String token, String password, String passwordConfirm) {
    }

    /** 아이디 찾기: 가입한 이메일로 아이디를 보낸다 */
    @PostMapping("/find-id")
    public ResponseEntity<Map<String, String>> findId(@RequestBody FindIdRequest body, HttpServletRequest request) {
        if (blank(body.email())) {
            return error(HttpStatus.BAD_REQUEST, "가입할 때 쓴 이메일을 입력하세요.");
        }
        String emailError = MemberFormat.emailError(body.email().trim());
        if (emailError != null) {
            return error(HttpStatus.BAD_REQUEST, emailError);
        }
        if (!ipLimiter.tryAcquireRecovery(request.getRemoteAddr())) {
            return error(HttpStatus.TOO_MANY_REQUESTS, ClientIpLimiter.recoveryBlockedMessage());
        }
        recoveryService.sendLoginIdMail(body.email());
        return ok(Map.of("message", AccountRecoveryService.REQUEST_ACCEPTED_MESSAGE));
    }

    /** 비밀번호 재설정 링크 요청 */
    @PostMapping("/password-reset")
    public ResponseEntity<Map<String, String>> requestReset(@RequestBody ResetRequest body, HttpServletRequest request) {
        if (blank(body.loginId()) || blank(body.email())) {
            return error(HttpStatus.BAD_REQUEST, "아이디와 가입한 이메일을 입력하세요.");
        }
        String emailError = MemberFormat.emailError(body.email().trim());
        if (emailError != null) {
            return error(HttpStatus.BAD_REQUEST, emailError);
        }
        if (!ipLimiter.tryAcquireRecovery(request.getRemoteAddr())) {
            return error(HttpStatus.TOO_MANY_REQUESTS, ClientIpLimiter.recoveryBlockedMessage());
        }
        recoveryService.sendPasswordResetMail(body.loginId(), body.email());
        return ok(Map.of("message", AccountRecoveryService.REQUEST_ACCEPTED_MESSAGE));
    }

    /** 재설정 링크가 쓸 수 있는지 (VALID / EXPIRED / INVALID). 토큰을 쓰지 않는다 */
    @PostMapping("/password-reset/check")
    public ResponseEntity<Map<String, String>> check(@RequestBody TokenRequest body) {
        TokenStatus status = recoveryService.checkResetToken(body.token());
        return ok(Map.of("result", status.name()));
    }

    /** 새 비밀번호 저장 */
    @PostMapping("/password-reset/confirm")
    public ResponseEntity<Map<String, String>> confirm(@RequestBody ResetConfirmRequest body) {
        // 빠진 값부터 알린다 (빈 본문에 "서로 다릅니다"라고 하지 않게)
        if (blank(body.token())) {
            return error(HttpStatus.BAD_REQUEST, "재설정 링크 정보가 없어요. 메일의 링크를 다시 눌러 주세요.");
        }
        if (body.password() == null || body.password().isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "새 비밀번호를 입력하세요.");
        }
        if (body.passwordConfirm() == null || body.passwordConfirm().isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "새 비밀번호 확인을 입력하세요.");
        }
        if (!body.password().equals(body.passwordConfirm())) {
            return error(HttpStatus.BAD_REQUEST, "비밀번호가 서로 다릅니다.");
        }
        ResetResult result = recoveryService.resetPassword(body.token(), body.password());
        return switch (result) {
            case DONE -> ok(Map.of("result", result.name(), "message", "비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요."));
            case WEAK_PASSWORD -> error(HttpStatus.BAD_REQUEST, PasswordRule.messageFor(body.password()));
            case EXPIRED -> error(HttpStatus.GONE, "링크 유효 시간이 지났어요. 재설정 메일을 다시 받아 주세요.");
            case INVALID -> error(HttpStatus.GONE, "이미 사용했거나 쓸 수 없는 링크예요. 재설정 메일을 다시 받아 주세요.");
        };
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static ResponseEntity<Map<String, String>> ok(Map<String, String> body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("message", message));
    }
}
