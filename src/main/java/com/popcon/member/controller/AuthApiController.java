package com.popcon.member.controller;

import com.popcon.common.constant.Policy;
import com.popcon.member.config.SocialLoginRegistrations;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.SignupForm;
import com.popcon.member.dto.SocialProfileForm;
import com.popcon.member.service.SocialLoginService;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.security.ClientIpLimiter;
import com.popcon.member.security.LoginMember;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.security.SocialLoginSession;
import com.popcon.member.security.SocialOAuth2UserService;
import com.popcon.member.security.SocialProfile;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import com.popcon.member.service.EmailVerificationService;
import com.popcon.member.service.EmailVerificationService.ResendResult;
import com.popcon.member.service.EmailVerificationService.VerifyResult;
import com.popcon.member.service.MemberFormat;
import com.popcon.member.service.MemberService;
import com.popcon.member.service.PartnerRequestService;
import com.popcon.member.service.PasswordRule;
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
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final SocialLoginRegistrations socialRegistrations;
    private final SocialLoginService socialLoginService;
    private final SocialLoginSession socialSession;
    private final ClientIpLimiter ipLimiter;

    public AuthApiController(AuthenticationConfiguration authenticationConfiguration,
                             MemberService memberService,
                             MemberMapper memberMapper,
                             EmailVerificationService verificationService,
                             PartnerRequestService partnerRequestService,
                             SocialLoginRegistrations socialRegistrations,
                             SocialLoginService socialLoginService,
                             SocialLoginSession socialSession,
                             ClientIpLimiter ipLimiter) throws Exception {
        this.authenticationManager = authenticationConfiguration.getAuthenticationManager();
        this.memberService = memberService;
        this.memberMapper = memberMapper;
        this.verificationService = verificationService;
        this.partnerRequestService = partnerRequestService;
        this.socialRegistrations = socialRegistrations;
        this.socialLoginService = socialLoginService;
        this.socialSession = socialSession;
        this.ipLimiter = ipLimiter;
    }

    public record LoginRequest(String loginId, String password) {
    }

    public record VerifyRequest(String token) {
    }

    /** 로그인한 회원 정보. role: user / organizer / admin */
    public record MeResponse(Long memberId, String loginId, String name, String nickname, String email,
                             String role, boolean emailVerified, boolean suspended, PartnerStatus partnerRequest,
                             boolean profileRequired) {
        static MeResponse from(Member m, PartnerRequest latest) {
            String role = switch (m.getRole()) {
                case "ROLE_ADMIN" -> "admin";
                case "ROLE_PARTNER" -> "organizer";
                default -> "user";
            };
            return new MeResponse(m.getMemberId(), m.getLoginId(), m.getName(), m.getNickname(), m.getEmail(),
                    role, m.isEmailVerified(), "SUSPENDED".equals(m.getStatus()),
                    latest == null ? null : new PartnerStatus(latest.getStatus(), latest.getRejectReason()),
                    SocialLoginService.isProfileRequired(m));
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
        if (!refreshSessionIfChanged(loginMember, member, request, response) && member.isEmailVerified()) {
            saveVerifiedSession(loginMember, request, response);
        }
        return ResponseEntity.ok(meOf(member));
    }

    /**
     * [A-02][A-03] 세션 권한·정지 상태를 DB 기준으로 맞춘다 (새로고침하면 반영).
     * 정지 해제처럼 세션을 끊지 않는 변경은 다시 로그인하지 않아도 반영된다.
     * 관계자 승인(ROLE_USER → ROLE_PARTNER)과 정지는 SessionEpochService가 그 전의 세션을 끊으므로 다시 로그인해야 한다.
     * 이 메서드는 Redis를 쓸 수 없어 세션이 끊기지 않은 경우에도 권한·정지 상태를 맞춘다.
     * 바뀐 게 없으면 아무것도 하지 않고 false.
     * <ul>
     *   <li>폼 로그인은 UsernamePasswordAuthenticationToken, 소셜 로그인은 OAuth2AuthenticationToken(같은 서비스)으로 다시 만든다</li>
     *   <li>DB에서 다시 만든 회원 객체에는 비밀번호 해시가 들어 있으므로 세션에 넣기 전에 지운다</li>
     *   <li>권한이 바뀌면 세션 ID를 새로 발급한다 (세션 고정 공격 방지)</li>
     * </ul>
     */
    private boolean refreshSessionIfChanged(LoginMember current, Member member,
                                            HttpServletRequest request, HttpServletResponse response) {
        boolean roleChanged = current.getAuthorities().stream()
                .noneMatch(authority -> member.getRole().equals(authority.getAuthority()));
        boolean suspensionChanged = current.isSuspended() != "SUSPENDED".equals(member.getStatus());
        if (!roleChanged && !suspensionChanged) {
            return false;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getPrincipal() != current) {
            return false;
        }

        LoginMember fresh;
        Authentication refreshed;
        if (authentication instanceof OAuth2AuthenticationToken social) {
            fresh = new LoginMember(member, String.valueOf(current.getAttributes().get("provider")));
            fresh.eraseCredentials();
            refreshed = new OAuth2AuthenticationToken(fresh, fresh.getAuthorities(),
                    social.getAuthorizedClientRegistrationId());
        } else {
            fresh = new LoginMember(member, true);
            fresh.eraseCredentials();
            refreshed = UsernamePasswordAuthenticationToken.authenticated(fresh, null, fresh.getAuthorities());
        }
        ((org.springframework.security.authentication.AbstractAuthenticationToken) refreshed)
                .setDetails(authentication.getDetails());

        if (roleChanged && request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(refreshed);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        return true;
    }

    /**
     * [M-02] 로그인. 5회 연속 실패 시 10분 잠금 (Policy).
     * 계정별 잠금과 별개로, 같은 IP의 실패가 한도에 차면 429로 막는다 (ClientIpLimiter - 여러 계정을 번갈아 대입하는 경우).
     */
    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest body,
                                   HttpServletRequest request, HttpServletResponse response) {
        String loginId = body.loginId() == null ? "" : body.loginId().trim();
        if (loginId.isEmpty() || body.password() == null || body.password().isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "아이디와 비밀번호를 입력하세요.");
        }
        String clientIp = request.getRemoteAddr();
        if (ipLimiter.isLoginBlocked(clientIp)) {
            return error(HttpStatus.TOO_MANY_REQUESTS, ClientIpLimiter.loginBlockedMessage());
        }
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(loginId, body.password()));
        } catch (LockedException e) {
            ipLimiter.recordLoginFailure(clientIp);
            return error(HttpStatus.UNAUTHORIZED, MemberService.LOCKED_MESSAGE);
        } catch (DisabledException e) {
            ipLimiter.recordLoginFailure(clientIp);
            return error(HttpStatus.UNAUTHORIZED, "탈퇴했거나 사용할 수 없는 계정입니다.");
        } catch (BadCredentialsException e) {
            boolean lockedNow = memberService.recordLoginFailure(loginId);
            ipLimiter.recordLoginFailure(clientIp);
            // 이번 실패로 잠겼으면 그 자리에서 알린다 (다음 시도에서야 알게 되지 않게)
            return error(HttpStatus.UNAUTHORIZED,
                    lockedNow ? MemberService.LOCKED_MESSAGE : "아이디 또는 비밀번호가 맞지 않습니다.");
        } catch (AuthenticationException e) {
            ipLimiter.recordLoginFailure(clientIp);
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
        // 세션 무효화 기준 시각과 비교할 로그인 시각 (SessionEpochService)
        SessionEpochService.stamp(request);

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
            fieldErrors.put("password", PasswordRule.messageFor(form.getPassword()));
        }
        putBirthDateError(fieldErrors, form.getBirthDate());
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

    /** [M-09] 켜진 소셜 로그인 (kakao, naver, google 중 키가 설정된 것). 화면은 이 버튼만 켠다 */
    @GetMapping("/social/providers")
    public List<String> socialProviders() {
        return socialRegistrations.enabledIds();
    }

    /** [M-09] 가입·로그인 확인 대기. type: ALREADY_REGISTERED(로그인할까요?) / NOT_REGISTERED(가입할까요?) */
    public record SocialPendingResponse(String type, String provider, String nickname) {
    }

    /** [M-09] 확인 대기 중인 소셜 로그인. 없거나 시간이 지났으면 204 */
    @GetMapping("/social/pending")
    public ResponseEntity<SocialPendingResponse> socialPending(HttpServletRequest request) {
        SocialLoginSession.Pending pending = socialSession.getPending(request.getSession(false));
        if (pending == null) {
            return ResponseEntity.noContent().build();
        }
        SocialProfile p = pending.profile();
        return ResponseEntity.ok(new SocialPendingResponse(pending.type().name(), p.provider(),
                p.nickname() != null ? p.nickname() : p.name()));
    }

    /**
     * [M-09] "로그인할까요?" / "가입할까요?"에 "예". 이미 가입된 계정이면 로그인, 아니면 가입 후 로그인.
     * 소셜 정보는 이 브라우저 세션에 대기시켜 둔 것만 쓴다.
     */
    @PostMapping("/social/pending/confirm")
    public ResponseEntity<?> confirmSocialPending(HttpServletRequest request, HttpServletResponse response) {
        SocialLoginSession.Pending pending = socialSession.getPending(request.getSession(false));
        if (pending == null) {
            return error(HttpStatus.GONE, "확인 시간이 지났어요. 소셜 로그인을 다시 해 주세요.");
        }
        socialSession.clearPending(request.getSession(false));
        SocialProfile profile = pending.profile();
        Member member;
        try {
            member = SocialOAuth2UserService.loginOrSignup(socialLoginService, profile);
        } catch (SocialLoginService.SocialLoginException e) {
            return error(HttpStatus.CONFLICT, e.getMessage());
        }

        // 세션 고정 공격 방지 후 폼 로그인과 같은 LoginMember로 로그인 상태를 저장한다
        request.changeSessionId();
        LoginMember principal = new LoginMember(member, profile.provider());
        // 기존 계정에 연결한 경우 DB의 비밀번호 해시가 들어 있다. 세션(Redis)에 남기지 않는다
        principal.eraseCredentials();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new OAuth2AuthenticationToken(principal, principal.getAuthorities(),
                profile.provider().toLowerCase(java.util.Locale.ROOT)));
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        SessionEpochService.stamp(request);
        return ResponseEntity.ok(meOf(member));
    }

    /** [M-09] "아니오". 대기 중인 소셜 정보를 버린다 */
    @PostMapping("/social/pending/cancel")
    public ResponseEntity<Void> cancelSocialPending(HttpServletRequest request) {
        socialSession.clearPending(request.getSession(false));
        return ResponseEntity.noContent().build();
    }

    /**
     * [M-09] 소셜 가입 회원의 추가 정보 입력 (이름·닉네임·이메일·휴대폰·생년월일·성별·약관).
     * 규칙은 일반 가입(M-01)과 같다. 이메일이 새로 들어오면 인증 메일을 보낸다 (M-10).
     */
    @PostMapping("/social/profile")
    public ResponseEntity<?> completeSocialProfile(@Valid @RequestBody SocialProfileForm form, BindingResult binding,
                                                   @AuthenticationPrincipal LoginMember loginMember) {
        if (loginMember == null) {
            return error(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : binding.getFieldErrors()) {
            fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        putBirthDateError(fieldErrors, form.getBirthDate());
        if (!fieldErrors.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "입력값을 확인해 주세요.", "fieldErrors", fieldErrors));
        }
        try {
            Member member = socialLoginService.completeProfile(loginMember.getMemberId(), form);
            return ResponseEntity.ok(meOf(member));
        } catch (MemberService.DuplicateMemberException e) {
            return ResponseEntity.badRequest().body(Map.of("message", "입력값을 확인해 주세요.",
                    "fieldErrors", Map.of("email", e.getMessage())));
        } catch (SocialLoginService.SocialLoginException e) {
            return error(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    /** [M-01] 아이디 중복확인. 가입 규칙에 맞지 않는 값은 "사용 가능"이라고 하지 않고 400으로 이유를 알린다 */
    @GetMapping("/check-login-id")
    public ResponseEntity<?> checkLoginId(@RequestParam(value = "loginId", required = false) String loginId) {
        String value = loginId == null ? "" : loginId.trim();
        String formatError = MemberFormat.loginIdError(value);
        if (formatError != null) {
            return error(HttpStatus.BAD_REQUEST, formatError);
        }
        return ResponseEntity.ok(Map.of("available", !memberService.isLoginIdTaken(value)));
    }

    /** [M-01] 이메일 중복확인. 형식·길이 규칙은 가입과 같다 */
    @GetMapping("/check-email")
    public ResponseEntity<?> checkEmail(@RequestParam(value = "email", required = false) String email) {
        String value = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String formatError = MemberFormat.emailError(value);
        if (formatError != null) {
            return error(HttpStatus.BAD_REQUEST, formatError);
        }
        return ResponseEntity.ok(Map.of("available", !memberService.isEmailTaken(value)));
    }

    /** [M-01][M-09] 생년월일 하한(MemberFormat.MIN_BIRTH_DATE)·만 14세. 이미 다른 오류가 있으면 그대로 둔다 */
    private static void putBirthDateError(Map<String, String> fieldErrors, LocalDate birthDate) {
        if (fieldErrors.containsKey("birthDate")) return;
        String message = MemberFormat.birthDateError(birthDate, LocalDate.now(Policy.ZONE));
        if (message != null) {
            fieldErrors.put("birthDate", message);
        }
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

    /** M-01 비밀번호 규칙: 8자 이상, 영문·숫자·특수문자 중 2종 이상 (기능설계서 5-1). 재설정·변경과 같은 규칙 */
    static boolean isStrongPassword(String password) {
        return PasswordRule.isStrong(password);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
