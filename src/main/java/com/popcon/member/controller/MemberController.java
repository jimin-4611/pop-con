package com.popcon.member.controller;

import com.popcon.common.constant.Policy;
import com.popcon.member.dto.SignupForm;
import com.popcon.member.service.EmailVerificationService;
import com.popcon.member.service.MemberService;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** [M-01] 회원가입, [M-02] 로그인 화면 */
@Controller
public class MemberController {

    private final MemberService memberService;
    private final EmailVerificationService emailVerificationService;

    public MemberController(MemberService memberService, EmailVerificationService emailVerificationService) {
        this.memberService = memberService;
        this.emailVerificationService = emailVerificationService;
    }

    @GetMapping("/login")
    public String loginForm(@RequestParam(name = "error", required = false) String error, Model model) {
        if (error != null) {
            model.addAttribute("errorMessage", switch (error) {
                case "locked" -> "로그인 5회 실패로 10분간 잠겼습니다. 잠시 후 다시 시도하세요.";
                case "disabled" -> "탈퇴했거나 사용할 수 없는 계정입니다.";
                default -> "아이디 또는 비밀번호가 맞지 않습니다.";
            });
        }
        return "member/login";
    }

    @GetMapping("/signup")
    public String signupForm(Model model) {
        model.addAttribute("form", new SignupForm());
        return "member/signup";
    }

    @PostMapping("/signup")
    public String signup(@Valid @ModelAttribute("form") SignupForm form, BindingResult binding,
                         RedirectAttributes redirect) {
        if (form.getPassword() != null && !form.getPassword().equals(form.getPasswordConfirm())) {
            binding.rejectValue("passwordConfirm", "mismatch", "비밀번호가 서로 다릅니다.");
        }
        if (!binding.hasFieldErrors("loginId") && memberService.isLoginIdTaken(form.getLoginId())) {
            binding.rejectValue("loginId", "duplicate", "이미 사용 중인 아이디입니다.");
        }
        if (!binding.hasFieldErrors("email") && memberService.isEmailTaken(form.getEmail().trim().toLowerCase())) {
            binding.rejectValue("email", "duplicate", "이미 가입된 이메일입니다.");
        }
        if (binding.hasErrors()) {
            return "member/signup";
        }
        try {
            memberService.signup(form);
        } catch (MemberService.DuplicateMemberException e) {
            binding.reject("duplicate", e.getMessage());
            return "member/signup";
        }
        if (emailVerificationService.isEnabled()) {
            redirect.addFlashAttribute("notice", "가입이 끝났습니다. " + form.getEmail().trim().toLowerCase()
                    + " 로 보낸 인증 메일의 링크를 " + Policy.EMAIL_TOKEN_MINUTES + "분 안에 눌러 주세요. (인증 전에는 예매할 수 없습니다)");
        } else {
            redirect.addFlashAttribute("notice", "가입이 끝났습니다. 로그인해 주세요. (개발 모드: 이메일 인증 생략)");
        }
        return "redirect:/login";
    }
}
