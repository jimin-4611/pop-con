package com.popcon.member.controller;

import com.popcon.member.dto.MyInfoDtos.EmailChange;
import com.popcon.member.dto.MyInfoDtos.MyPartnerStatus;
import com.popcon.member.dto.MyInfoDtos.MyProfile;
import com.popcon.member.dto.MyInfoDtos.PasswordChange;
import com.popcon.member.dto.MyInfoDtos.ProfileUpdate;
import com.popcon.member.dto.MyInfoDtos.Withdrawal;
import com.popcon.member.dto.PartnerApplicationForm;
import com.popcon.member.security.LoginMember;
import com.popcon.member.security.SessionEpochService;
import com.popcon.member.service.MyAccountException;
import com.popcon.member.service.MyInfoService;
import com.popcon.member.service.PartnerRequestService;
import com.popcon.member.service.SocialLoginService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * [M-05] 내 정보 API (/api/my/**, 로그인 필요 - SecurityConfig anyRequest().authenticated()).
 * 소셜 계정 연결은 화면이 /oauth2/authorization/{provider}?mode=link 로 보내고(M-09 흐름),
 * 여기서는 목록과 해제만 한다.
 * [M-08] 관계자 신청 현황·신청 (/api/my/partner-request): 가입한 뒤에도 내 정보에서 관계자 유형을 신청한다.
 */
@RestController
@RequestMapping("/api/my")
public class MyInfoApiController {

    private static final Set<String> PROVIDERS = Set.of("KAKAO", "NAVER", "GOOGLE");

    private final MyInfoService myInfoService;
    private final SocialLoginService socialLoginService;
    private final SessionEpochService sessionEpochs;
    private final PartnerRequestService partnerRequestService;

    public MyInfoApiController(MyInfoService myInfoService, SocialLoginService socialLoginService,
                               SessionEpochService sessionEpochs, PartnerRequestService partnerRequestService) {
        this.myInfoService = myInfoService;
        this.socialLoginService = socialLoginService;
        this.sessionEpochs = sessionEpochs;
        this.partnerRequestService = partnerRequestService;
    }

    @GetMapping("/profile")
    public ResponseEntity<MyProfile> profile(@AuthenticationPrincipal LoginMember member) {
        return noStore(myInfoService.profile(memberId(member)));
    }

    @PutMapping("/profile")
    public ResponseEntity<MyProfile> updateProfile(@RequestBody ProfileUpdate request,
                                                   @AuthenticationPrincipal LoginMember member) {
        return noStore(myInfoService.updateProfile(memberId(member), request));
    }

    /** 이메일 변경 → 새 주소로 인증 메일 (M-10 링크) */
    @PostMapping("/email")
    public ResponseEntity<MyProfile> changeEmail(@RequestBody EmailChange request,
                                                 @AuthenticationPrincipal LoginMember member) {
        return noStore(myInfoService.changeEmail(memberId(member), request));
    }

    /** 비밀번호를 바꾸면 다른 기기·브라우저의 로그인은 끊고, 바꾼 이 브라우저만 로그인 상태로 둔다 (SessionEpochService) */
    @PostMapping("/password")
    public ResponseEntity<Map<String, String>> changePassword(@RequestBody PasswordChange request,
                                                              @AuthenticationPrincipal LoginMember member,
                                                              HttpServletRequest httpRequest) {
        long memberId = memberId(member);
        myInfoService.changePassword(memberId, request);
        // 서비스 트랜잭션이 커밋된 뒤다 (공통 규칙 8: DB 커밋 후 Redis)
        sessionEpochs.revokeKeepingCurrent(memberId, httpRequest.getSession(false));
        return noStore(Map.of("message", "비밀번호를 바꿨어요."));
    }

    /** 탈퇴 후 이 브라우저의 로그인도 끝낸다. 다른 기기에 남은 로그인도 다음 요청에서 끊긴다 (SessionEpochService) */
    @PostMapping("/withdraw")
    public ResponseEntity<Map<String, String>> withdraw(@RequestBody Withdrawal request,
                                                        @AuthenticationPrincipal LoginMember member,
                                                        HttpServletRequest httpRequest,
                                                        HttpServletResponse httpResponse) {
        long memberId = memberId(member);
        myInfoService.withdraw(memberId, request);
        sessionEpochs.revoke(memberId);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        new SecurityContextLogoutHandler().logout(httpRequest, httpResponse, authentication);
        return noStore(Map.of("message", "탈퇴가 끝났어요. 그동안 팝콘을 이용해 주셔서 고마워요."));
    }

    /** [M-05][M-09] 소셜 계정 연결 해제. provider: kakao / naver / google */
    @DeleteMapping("/social/{provider}")
    public ResponseEntity<MyProfile> unlinkSocial(@PathVariable("provider") String provider,
                                                  @AuthenticationPrincipal LoginMember member) {
        long memberId = memberId(member);
        String code = provider == null ? "" : provider.toUpperCase(Locale.ROOT);
        if (!PROVIDERS.contains(code)) {
            throw new MyAccountException(HttpStatus.NOT_FOUND, "지원하지 않는 소셜 서비스예요.");
        }
        if (member.isSuspended()) {
            throw new MyAccountException(HttpStatus.FORBIDDEN, "이용이 제한된 계정은 정보를 바꿀 수 없어요.");
        }
        try {
            socialLoginService.unlink(memberId, code);
        } catch (SocialLoginService.SocialLoginException e) {
            throw new MyAccountException(HttpStatus.CONFLICT, e.getMessage());
        }
        return noStore(myInfoService.profile(memberId));
    }

    /** [M-08] 내 관계자 신청 현황 (승인받은 유형, 가장 최근 신청과 반려 사유) */
    @GetMapping("/partner-request")
    public ResponseEntity<MyPartnerStatus> partnerRequest(@AuthenticationPrincipal LoginMember member) {
        return noStore(partnerRequestService.myStatus(memberId(member)));
    }

    /**
     * [M-08] 관계자 신청 (ORGANIZER / STAY / SELLER 중 아직 없는 유형). 입력 칸은 가입 때 주최사 신청과 같다.
     * 심사 중 신청이 있으면 409, 정지 계정은 403 (SuspendedMemberInterceptor가 먼저 막고, 서비스도 다시 본다).
     */
    @PostMapping("/partner-request")
    public ResponseEntity<?> applyPartner(@Valid @RequestBody PartnerApplicationForm form, BindingResult binding,
                                          @AuthenticationPrincipal LoginMember member) {
        long memberId = memberId(member);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : binding.getFieldErrors()) {
            fieldErrors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        if (!fieldErrors.isEmpty()) {
            return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                    .body(Map.of("message", "입력값을 확인해 주세요.", "fieldErrors", fieldErrors));
        }
        return noStore(partnerRequestService.apply(memberId, form.getTypes(), form));
    }

    @ExceptionHandler(MyAccountException.class)
    public ResponseEntity<Map<String, Object>> handle(MyAccountException e) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", e.getMessage());
        if (e.getField() != null) {
            body.put("fieldErrors", Map.of(e.getField(), e.getMessage()));
        }
        return ResponseEntity.status(e.getStatus()).cacheControl(CacheControl.noStore()).body(body);
    }

    private static long memberId(LoginMember member) {
        if (member == null) throw new MyAccountException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        return member.getMemberId();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
