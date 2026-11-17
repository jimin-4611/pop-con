package com.popcon.member.controller;

import com.popcon.common.constant.Policy;
import com.popcon.member.security.LoginMember;
import com.popcon.member.service.EmailVerificationService;
import com.popcon.member.service.EmailVerificationService.ResendResult;
import com.popcon.member.service.EmailVerificationService.VerifyResult;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** [M-10] 이메일 인증 링크 처리와 인증 메일 재발송 */
@Controller
public class EmailVerificationController {

    private final EmailVerificationService verificationService;

    public EmailVerificationController(EmailVerificationService verificationService) {
        this.verificationService = verificationService;
    }

    /** 메일 속 링크. 로그인하지 않아도 열린다. */
    @GetMapping("/verify-email")
    public String verify(@RequestParam(name = "token", required = false) String token,
                         @AuthenticationPrincipal LoginMember loginMember, Model model) {
        VerifyResult result = verificationService.verifySignup(token);
        if (loginMember != null && (result == VerifyResult.VERIFIED || result == VerifyResult.ALREADY_VERIFIED)
                && loginMember.getMemberId().equals(verificationService.findMemberIdByToken(token))) {
            loginMember.markEmailVerified();
        }
        model.addAttribute("result", result.name());
        model.addAttribute("loggedIn", loginMember != null);
        return "member/verify-result";
    }

    /** 인증 상태와 재발송 버튼 */
    @GetMapping("/my/verify-email")
    public String status(@AuthenticationPrincipal LoginMember loginMember, Model model) {
        boolean verified = verificationService.isVerified(loginMember.getMemberId());
        if (verified) {
            loginMember.markEmailVerified();
        }
        model.addAttribute("verified", verified);
        model.addAttribute("waitSeconds", verificationService.resendWaitSeconds(loginMember.getMemberId()));
        model.addAttribute("minutes", Policy.EMAIL_TOKEN_MINUTES);
        return "member/verify-email";
    }

    @PostMapping("/my/verify-email/resend")
    public String resend(@AuthenticationPrincipal LoginMember loginMember, RedirectAttributes redirect) {
        ResendResult result = verificationService.resendSignupVerification(loginMember.getMemberId());
        switch (result) {
            case SENT -> redirect.addFlashAttribute("notice",
                    "인증 메일을 다시 보냈습니다. 이전에 받은 링크는 더 이상 쓸 수 없습니다.");
            case ALREADY_VERIFIED -> {
                loginMember.markEmailVerified();
                redirect.addFlashAttribute("notice", "이미 이메일 인증을 마쳤습니다.");
            }
            case TOO_SOON -> redirect.addFlashAttribute("errorMessage",
                    "방금 메일을 보냈습니다. 잠시 후 다시 시도해 주세요.");
            case NOT_ALLOWED -> redirect.addFlashAttribute("errorMessage",
                    "인증 메일을 보낼 수 없는 계정입니다.");
        }
        return "redirect:/my/verify-email";
    }
}
