package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.dto.SignupForm;
import com.popcon.member.mapper.MemberMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/** 회원가입·로그인 결과 처리 */
@Service
public class MemberService {

    private final MemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;

    public MemberService(MemberMapper memberMapper, PasswordEncoder passwordEncoder,
                         EmailVerificationService emailVerificationService) {
        this.memberMapper = memberMapper;
        this.passwordEncoder = passwordEncoder;
        this.emailVerificationService = emailVerificationService;
    }

    public boolean isLoginIdTaken(String loginId) {
        return memberMapper.existsByLoginId(loginId);
    }

    public boolean isEmailTaken(String email) {
        return memberMapper.existsByEmail(email);
    }

    /**
     * [M-01] 회원가입. 아이디·이메일 중복은 UNIQUE 키가 최종 판정한다 (동시 가입 대비).
     * [M-10] 같은 트랜잭션에서 인증 메일을 발송함에 넣고, 커밋 후 발송한다.
     *
     * @throws DuplicateMemberException 아이디나 이메일이 이미 쓰이는 경우
     */
    @Transactional
    public Long signup(SignupForm form) {
        Member member = new Member();
        member.setLoginId(form.getLoginId());
        member.setPassword(passwordEncoder.encode(form.getPassword()));
        member.setName(form.getName().trim());
        member.setNickname(form.getNickname().trim());
        member.setEmail(form.getEmail().trim().toLowerCase());
        try {
            memberMapper.insert(member);
        } catch (DuplicateKeyException e) {
            throw new DuplicateMemberException("이미 사용 중인 아이디 또는 이메일입니다.", e);
        }
        emailVerificationService.issueSignupVerification(member);
        return member.getMemberId();
    }

    @Transactional
    public void recordLoginSuccess(Long memberId) {
        memberMapper.updateLoginSuccess(memberId, now());
    }

    /** 로그인 실패 기록. 5회째 실패면 10분 잠금 (정책값은 Policy) */
    @Transactional
    public void recordLoginFailure(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return;
        }
        LocalDateTime now = now();
        memberMapper.updateLoginFailure(loginId, now, Policy.LOGIN_MAX_FAIL,
                now.plusMinutes(Policy.LOGIN_LOCK_MINUTES));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }

    public static class DuplicateMemberException extends RuntimeException {
        public DuplicateMemberException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
