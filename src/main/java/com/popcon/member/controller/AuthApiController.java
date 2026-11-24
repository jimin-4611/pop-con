package com.popcon.member.controller;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.SignupForm;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.EmailVerificationService;
import com.popcon.member.service.EmailVerificationService.ResendResult;
import com.popcon.member.service.EmailVerificationService.VerifyResult;
import com.popcon.member.service.MemberService;
import com.popcon.member.service.PartnerRequestService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.Period;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * React 화면용 회원 API.
 * [M-01] 가입, [M-02] 로그인·로그아웃(로그아웃은 SecurityConfig), [M-10] 이메일 인증.
 * 세션 쿠키 방식은 기존 폼 로그인과 같다. 실패 횟수·잠금도 MemberService를 그대로 쓴다.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthApiController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();
    private final MemberService memberService;
    private final MemberMapper memberMapper;
    private final EmailVerificationService verificationService;
    private final PartnerRequestService partnerRequestService;

    /** "만 14세 이상 이용 동의" 약관과 맞춘 가입 가능 나이 */
    private static final int MIN_SIGNUP_AGE = 14;

    public AuthApiController(AuthenticationConfiguration authenticationConfiguration,
                             MemberService memberService,
                             MemberMapper memberMapper,
                             EmailVerificationService verificationService,
                             PartnerRequestService partnerRequestService) throws Exception {
        this.authenticationManager = authenticationConfiguration.getAuthenticationManager();
        this.memberService = memberService;
        this.memberMapper = memberMapper;
        this.verificationService = verificationService;
        this.partnerRequestService = partnerRequestService;
    }

    public record LoginRequest(String loginId, String password) {
    }

    public record VerifyRequest(String token) {
    }

    /** 로그인한 회원 정보. role: user / organizer / admin */
    public record MeResponse(Long memberId, String loginId, String name, String nickname, String email,
                             String role, boolean emailVerified, boolean suspended, PartnerStatus partnerRequest) {
        static MeResponse from(Member m, PartnerRequest latest) {
            String role = switch (m.getRole()) {
                case "ROLE_ADMIN" -> "admin";
                case "ROLE_PARTNER" -> "organizer";
                default -> "user";
            };
            return new MeResponse(m.getMemberId(), m.getLoginId(), m.getName(), m.getNickname(), m.getEmail(),
                    role, m.isEmailVerified(), "SUSPENDED".equals(m.getStatus()),
                    latest == null ? null : new PartnerStatus(latest.getStatus(), latest.getRejectReason()));
        }
    }

    /** [M-08] 가장 최근 관계자 신청 상태: PENDING / APPROVED / REJECTED(사유) */
    public record PartnerStatus(String status, String rejectReason) {
    }

    private MeResponse meOf(Member member) {
        return MeResponse.from(member, partnerRequestService.findLatest(member.getMemberId()));
    }

    /** CSRF 쿠키(XSRF-TOKEN)를 내려받는다. React가 첫 POST 전에 부른다 */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    /** 현재 로그인 회원. 로그인 전이면 204 */
    @GetMapping("/me")
    public ResponseEntity<MeResponse> me(@AuthenticationPrincipal LoginMember loginMember,
                                         HttpServletRequest request, HttpServletResponse response) {
        if (loginMember == null) {
            return ResponseEntity.noContent().build();
        }
        Member member = memberMapper.findById(loginMember.getMemberId());
        if (member == null || "WITHDRAWN".equals(member.getStatus())) {
            return ResponseEntity.noContent().build();
        }
        if (member.isEmailVerified()) {
            saveVerifiedSession(loginMember, request, response);
        }
        return ResponseEntity.ok(meOf(member));
    }

    /** [M-02] 로그인. 5회 연속 실패 시 10분 잠금 (Policy) */
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest body,
                                   HttpServletRequest request, HttpServletResponse response) {
        String loginId = body.loginId() == null ? "" : body.loginId().trim();
        if (loginId.isEmpty() || body.password() == null || body.password().isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "아이디와 비밀번호를 입력하세요.");
        }
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(loginId, body.password()));
        } catch (LockedException e) {
            return error(HttpStatus.UNAUTHORIZED, "로그인 " + Policy.LOGIN_MAX_FAIL + "회 실패로 "
                    + Policy.LOGIN_LOCK_MINUTES + "분간 잠겼습니다. 잠시 후 다시 시도하세요.");
        } catch (DisabledException e) {
            return error(HttpStatus.UNAUTHORIZED, "탈퇴했거나 사용할 수 없는 계정입니다.");
        } catch (BadCredentialsException e) {
            memberService.recordLoginFailure(loginId);
            return error(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다.");
        } catch (AuthenticationException e) {
            return error(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 맞지 않습니다.");
        }

        // 세션 고정 공격 방지: 로그인 전 세션이 있으면 ID를 바꾼다
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        LoginMember principal = (LoginMember) authentication.getPrincipal();
        memberService.recordLoginSuccess(principal.getMemberId());
        return ResponseEntity.ok(meOf(memberMapper.findById(principal.getMemberId())));
    }

    /** [M-01] 회원가입. 인증이 켜져 있으면 인증 메일을 보낸다 (M-10) */
    @PostMapping("/signup")
    public ResponseEntity<?> signup(@Valid @RequestBody SignupForm form, BindingResult binding) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : binding.getFieldErrors()) {
            fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        if (!fieldErrors.containsKey("password") && !isStrongPassword(form.getPassword())) {
            fieldErrors.put("password", "비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.");
        }
        if (form.getBirthDate() != null && !fieldErrors.containsKey("birthDate")
                && Period.between(form.getBirthDate(), LocalDate.now(Policy.ZONE)).getYears() < MIN_SIGNUP_AGE) {
            fieldErrors.put("birthDate", "만 " + MIN_SIGNUP_AGE + "세 이상만 가입할 수 있습니다.");
        }
        if (form.isOrganizer() && form.getOrganizer() == null) {
            fieldErrors.put("organizer", "행사 주최사 신청 정보를 입력하세요.");
        }
        if (!form.isOrganizer()) {
            form.setOrganizer(null); // 일반 관람객이면 주최사 입력값은 무시
        }
        if (form.getPassword() != null && !form.getPassword().equals(form.getPasswordConfirm())) {
            fieldErrors.putIfAbsent("passwordConfirm", "비밀번호가 서로 다릅니다.");
        }
        if (!fieldErrors.containsKey("loginId") && memberService.isLoginIdTaken(form.getLoginId())) {
            fieldErrors.put("loginId", "이미 사용 중인 아이디입니다.");
        }
        String email = form.getEmail() == null ? null : form.getEmail().trim().toLowerCase();
        if (!fieldErrors.containsKey("email") && email != null && memberService.isEmailTaken(email)) {
            fieldErrors.put("email", "이미 가입된 이메일입니다.");
        }
        if (!fieldErrors.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "입력값을 확인해 주세요.", "fieldErrors", fieldErrors));
        }
        try {
            memberService.signup(form);
        } catch (MemberService.DuplicateMemberException | PartnerRequestService.AlreadyPendingException e) {
            return error(HttpStatus.CONFLICT, e.getMessage());
        }
        boolean verificationRequired = verificationService.isEnabled();
        String message = verificationRequired
                ? email + " 로 보낸 인증 메일의 링크를 " + Policy.EMAIL_TOKEN_MINUTES + "분 안에 눌러 주세요. 인증 전에는 예매할 수 없습니다."
                : "가입이 끝났습니다. 로그인해 주세요.";
        if (form.isOrganizer()) {
            message += " 행사 주최사 신청은 관리자 승인 후 적용되며, 그 전까지는 일반 회원 기능을 쓸 수 있습니다.";
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("message", message, "emailVerificationRequired", verificationRequired));
    }

    @GetMapping("/check-login-id")
    public Map<String, Boolean> checkLoginId(@RequestParam("loginId") String loginId) {
        return Map.of("available", !memberService.isLoginIdTaken(loginId.trim()));
    }

    @GetMapping("/check-email")
    public Map<String, Boolean> checkEmail(@RequestParam("email") String email) {
        return Map.of("available", !memberService.isEmailTaken(email.trim().toLowerCase()));
    }

    /**
     * [M-10] 메일 링크의 토큰으로 인증. 메일 링크(GET /verify-email)는 React 화면으로 넘기기만 하고,
     * 실제 인증은 화면이 이 POST를 부를 때 한다 (메일 보안 검사기가 링크를 미리 열어도 토큰이 소모되지 않게).
     */
    @PostMapping("/verify-email")
    public Map<String, String> verifyEmail(@RequestBody VerifyRequest body,
                                           @AuthenticationPrincipal LoginMember loginMember,
                                           HttpServletRequest request, HttpServletResponse response) {
        VerifyResult result = verificationService.verifySignup(body.token());
        if (loginMember != null && (result == VerifyResult.VERIFIED || result == VerifyResult.ALREADY_VERIFIED)
                && loginMember.getMemberId().equals(verificationService.findMemberIdByToken(body.token()))) {
            saveVerifiedSession(loginMember, request, response);
        }
        return Map.of("result", result.name());
    }

    /** [M-10] 인증 메일 다시 받기 (로그인 필요) */
    @PostMapping("/verify-email/resend")
    public ResponseEntity<?> resend(@AuthenticationPrincipal LoginMember loginMember,
                                    HttpServletRequest request, HttpServletResponse response) {
        if (loginMember == null) {
            return error(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        ResendResult result = verificationService.resendSignupVerification(loginMember.getMemberId());
        return switch (result) {
            case SENT -> ResponseEntity.ok(Map.of("result", result.name(),
                    "message", "인증 메일을 다시 보냈습니다. 이전에 받은 링크는 더 이상 쓸 수 없습니다."));
            case ALREADY_VERIFIED -> {
                saveVerifiedSession(loginMember, request, response);
                yield ResponseEntity.ok(Map.of("result", result.name(), "message", "이미 이메일 인증을 마쳤습니다."));
            }
            case TOO_SOON -> error(HttpStatus.TOO_MANY_REQUESTS, "방금 메일을 보냈습니다. "
                    + verificationService.resendWaitSeconds(loginMember.getMemberId()) + "초 뒤에 다시 시도해 주세요.");
            case NOT_ALLOWED -> error(HttpStatus.FORBIDDEN, "인증 메일을 보낼 수 없는 계정입니다.");
        };
    }

    /** [M-10] Redis 세션에서 인증 상태가 바뀐 경우에만 SecurityContext를 다시 저장한다. */
    private void saveVerifiedSession(LoginMember member, HttpServletRequest request, HttpServletResponse response) {
        if (member.isEmailVerified()) return;
        member.markEmailVerified();
        securityContextRepository.saveContext(SecurityContextHolder.getContext(), request, response);
    }

    /** M-01 비밀번호 규칙: 8자 이상, 영문·숫자·특수문자 중 2종 이상 (기능설계서 5-1) */
    static boolean isStrongPassword(String password) {
        if (password == null || password.length() < 8) {
            return false;
        }
        int kinds = 0;
        if (password.matches(".*[A-Za-z].*")) kinds++;
        if (password.matches(".*[0-9].*")) kinds++;
        if (password.matches(".*[^A-Za-z0-9].*")) kinds++;
        return kinds >= 2;
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
