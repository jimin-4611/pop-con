package com.popcon.member.controller;

import com.popcon.member.dto.SignupForm;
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

/** 회원가입·로그인 화면. TODO(확인 필요): 기능 ID(M-xx) 확인 후 주석 보완 */
@Controller
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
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
        redirect.addFlashAttribute("notice", "가입이 끝났습니다. 로그인해 주세요.");
        return "redirect:/login";
    }
}
