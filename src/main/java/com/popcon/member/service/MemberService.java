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

    /** [M-02] 계정 잠금 안내 (잠기는 그 실패 응답과, 잠긴 동안의 시도에 같은 문구) */
    public static final String LOCKED_MESSAGE = "로그인 " + Policy.LOGIN_MAX_FAIL + "회 실패로 "
            + Policy.LOGIN_LOCK_MINUTES + "분간 잠겼습니다. 잠시 후 다시 시도하세요.";

    private final MemberMapper memberMapper;
    private final PasswordEncoder passwordEncoder;
    private final EmailVerificationService emailVerificationService;
    private final PartnerRequestService partnerRequestService;

    public MemberService(MemberMapper memberMapper, PasswordEncoder passwordEncoder,
                         EmailVerificationService emailVerificationService,
                         PartnerRequestService partnerRequestService) {
        this.memberMapper = memberMapper;
        this.passwordEncoder = passwordEncoder;
        this.emailVerificationService = emailVerificationService;
        this.partnerRequestService = partnerRequestService;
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
     * [M-08] 행사 주최사로 가입하면 같은 트랜잭션에서 관계자 신청(PENDING)도 만든다.
     *        회원은 ROLE_USER로 저장되어 승인 전까지 일반 회원 기능만 쓴다.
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
        member.setPhone(form.getPhone().trim());
        member.setBirthDate(form.getBirthDate());
        member.setGender(form.getGender());
        member.setTermsAgreedAt(now().withNano(0));
        member.setMarketingAgreed(form.isAgreeMarketing());
        try {
            memberMapper.insert(member);
        } catch (DuplicateKeyException e) {
            throw new DuplicateMemberException("이미 사용 중인 아이디 또는 이메일입니다.", e);
        }
        if (form.isOrganizer()) {
            partnerRequestService.applyOrganizer(member.getMemberId(), form.getOrganizer());
        }
        emailVerificationService.issueSignupVerification(member);
        return member.getMemberId();
    }

    @Transactional
    public void recordLoginSuccess(Long memberId) {
        memberMapper.updateLoginSuccess(memberId, now());
    }

    /**
     * 로그인 실패 기록. 5회째 실패면 10분 잠금 (정책값은 Policy).
     *
     * @return 이번 실패로 계정이 잠겼으면 true. 5번째 실패 응답에서 바로 잠금을 알리는 데 쓴다
     */
    @Transactional
    public boolean recordLoginFailure(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return false;
        }
        LocalDateTime now = now();
        if (memberMapper.updateLoginFailure(loginId, now, Policy.LOGIN_MAX_FAIL,
                now.plusMinutes(Policy.LOGIN_LOCK_MINUTES)) == 0) {
            return false; // 없는 아이디이거나 이미 잠긴 동안 (잠긴 동안은 보통 LockedException이 먼저 난다)
        }
        Member member = memberMapper.findByLoginId(loginId);
        return member != null && member.getLockedUntil() != null && member.getLockedUntil().isAfter(now);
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
