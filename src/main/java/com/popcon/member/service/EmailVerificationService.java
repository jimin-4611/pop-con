package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailType;
import com.popcon.mail.service.MailService;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * [M-10] 가입 이메일 인증.
 * 가입 시 1회용 링크(유효 30분)를 메일로 보내고, 링크를 누르면 member.email_verified = 1.
 * 다른 파트(예매·응모·펀딩 개설)는 {@link #isVerified(Long)}로 확인한다.
 */
@Service
public class EmailVerificationService {

    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    private static final int TOKEN_BYTES = 32;

    private final EmailVerificationMapper verificationMapper;
    private final MemberMapper memberMapper;
    private final MailService mailService;
    private final String baseUrl;
    private final boolean enabled;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param enabled false면 개발용: 가입 즉시 인증된 것으로 처리하고 메일을 보내지 않는다.
     *                (popcon.email-verification.enabled, 기본 true. 운영에서는 끄지 않는다)
     */
    public EmailVerificationService(EmailVerificationMapper verificationMapper, MemberMapper memberMapper,
                                    MailService mailService, @Value("${popcon.base-url}") String baseUrl,
                                    @Value("${popcon.email-verification.enabled:true}") boolean enabled) {
        this.verificationMapper = verificationMapper;
        this.memberMapper = memberMapper;
        this.mailService = mailService;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.enabled = enabled;
        if (!enabled) {
            log.warn("[M-10] 이메일 인증이 꺼져 있습니다 (popcon.email-verification.enabled=false). "
                    + "가입하면 바로 인증된 것으로 처리합니다. 개발용 설정입니다.");
        }
    }

    /** 이메일 인증을 실제로 하는지 (false면 개발용 생략 모드) */
    public boolean isEnabled() {
        return enabled;
    }

    /** 인증 결과 */
    public enum VerifyResult {
        /** 이번에 인증됨 */
        VERIFIED,
        /** 이미 인증된 회원 (같은 링크를 다시 누른 경우 등) */
        ALREADY_VERIFIED,
        /** 30분이 지난 링크 */
        EXPIRED,
        /** 없는 토큰, 이미 쓴 토큰, 다시 보내서 무효가 된 토큰 */
        INVALID
    }

    /** 재발송 결과 */
    public enum ResendResult { SENT, ALREADY_VERIFIED, TOO_SOON, NOT_ALLOWED }

    /**
     * 가입 인증 메일 발급. 가입 트랜잭션 안에서 부른다 (롤백되면 메일도 안 나간다).
     */
    @Transactional
    public void issueSignupVerification(Member member) {
        if (!enabled) {
            memberMapper.updateEmailVerified(member.getMemberId());
            return;
        }
        LocalDateTime now = now();
        String token = newToken();

        EmailVerification verification = new EmailVerification();
        verification.setMemberId(member.getMemberId());
        verification.setToken(token);
        verification.setPurpose(EmailVerification.SIGNUP);
        verification.setExpiresAt(now.plusMinutes(Policy.EMAIL_TOKEN_MINUTES));
        verificationMapper.insert(verification);

        mailService.enqueue(member.getMemberId(), member.getEmail(), MailType.SIGNUP_VERIFY,
                "[팝콘] 이메일 인증을 완료해 주세요",
                "mail/signup-verify",
                Map.of("nickname", member.getNickname(),
                       "link", baseUrl + "/verify-email?token=" + token,
                       "minutes", Policy.EMAIL_TOKEN_MINUTES));
    }

    /**
     * [M-05] 이메일을 바꾼 뒤 새 주소로 인증 메일을 보낸다. 링크·인증 처리는 가입 인증과 같다 (purpose SIGNUP,
     * /verify-email). 이전에 보낸 인증 링크는 무효가 된다. 바꾸는 트랜잭션 안에서 부른다.
     * TODO(확인 필요): purpose에 이메일 변경용 값(CHANGE 등)을 따로 둘지. DDL 주석은 SIGNUP / RESET만 있다.
     */
    @Transactional
    public void issueEmailChangeVerification(Member member) {
        if (!enabled) {
            memberMapper.updateEmailVerified(member.getMemberId());
            return;
        }
        LocalDateTime now = now();
        verificationMapper.expireUnused(member.getMemberId(), EmailVerification.SIGNUP, now);
        String token = newToken();

        EmailVerification verification = new EmailVerification();
        verification.setMemberId(member.getMemberId());
        verification.setToken(token);
        verification.setPurpose(EmailVerification.SIGNUP);
        verification.setExpiresAt(now.plusMinutes(Policy.EMAIL_TOKEN_MINUTES));
        verificationMapper.insert(verification);

        mailService.enqueue(member.getMemberId(), member.getEmail(), MailType.SIGNUP_VERIFY,
                "[팝콘] 바꾼 이메일 주소를 인증해 주세요",
                "mail/email-change-verify",
                Map.of("nickname", member.getNickname(),
                       "link", baseUrl + "/verify-email?token=" + token,
                       "minutes", Policy.EMAIL_TOKEN_MINUTES));
    }

    /** [M-05] 인증 메일(가입·이메일 변경)을 마지막으로 발급한 뒤 재발송 간격이 아직 안 지났는지 */
    public boolean isResendTooSoon(Long memberId) {
        return resendWaitSeconds(memberId) > 0;
    }

    /**
     * 인증 메일 다시 보내기. 이전에 보낸 링크는 무효가 된다.
     */
    @Transactional
    public ResendResult resendSignupVerification(Long memberId) {
        Member member = memberMapper.findById(memberId);
        if (member == null || member.getEmail() == null || "WITHDRAWN".equals(member.getStatus())) {
            return ResendResult.NOT_ALLOWED;
        }
        if (member.isEmailVerified()) {
            return ResendResult.ALREADY_VERIFIED;
        }
        LocalDateTime now = now();
        LocalDateTime latest = verificationMapper.findLatestCreatedAt(memberId, EmailVerification.SIGNUP);
        if (latest != null && latest.plusSeconds(Policy.EMAIL_RESEND_COOLDOWN_SECONDS).isAfter(now)) {
            return ResendResult.TOO_SOON;
        }
        verificationMapper.expireUnused(memberId, EmailVerification.SIGNUP, now);
        issueSignupVerification(member);
        return ResendResult.SENT;
    }

    /** 재발송까지 남은 초. 바로 보낼 수 있으면 0 */
    public long resendWaitSeconds(Long memberId) {
        LocalDateTime latest = verificationMapper.findLatestCreatedAt(memberId, EmailVerification.SIGNUP);
        if (latest == null) {
            return 0;
        }
        long left = Duration.between(now(), latest.plusSeconds(Policy.EMAIL_RESEND_COOLDOWN_SECONDS)).toSeconds();
        return Math.max(0, left);
    }

    /**
     * 메일 링크로 인증. 토큰 사용 처리는 조건부 UPDATE 한 번이라 같은 링크를 동시에 눌러도 한 번만 성공한다.
     */
    @Transactional
    public VerifyResult verifySignup(String token) {
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            return VerifyResult.INVALID;
        }
        EmailVerification verification = verificationMapper.findByToken(token);
        if (verification == null || !EmailVerification.SIGNUP.equals(verification.getPurpose())) {
            return VerifyResult.INVALID;
        }
        Member member = memberMapper.findById(verification.getMemberId());
        if (member == null || "WITHDRAWN".equals(member.getStatus())) {
            return VerifyResult.INVALID;
        }
        if (member.isEmailVerified()) {
            return VerifyResult.ALREADY_VERIFIED;
        }
        LocalDateTime now = now();
        if (verification.getUsedAt() != null) {
            return VerifyResult.INVALID;
        }
        if (!verification.getExpiresAt().isAfter(now)) {
            return VerifyResult.EXPIRED;
        }
        if (verificationMapper.markUsed(verification.getVerificationId(), now) == 0) {
            // 그 사이 다른 요청이 먼저 썼거나 막 만료됨
            Member reloaded = memberMapper.findById(member.getMemberId());
            return reloaded != null && reloaded.isEmailVerified() ? VerifyResult.ALREADY_VERIFIED : VerifyResult.INVALID;
        }
        memberMapper.updateEmailVerified(member.getMemberId());
        return VerifyResult.VERIFIED;
    }

    /** 토큰의 주인 회원 ID. 없으면 null (화면에서 로그인 세션 갱신용) */
    public Long findMemberIdByToken(String token) {
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            return null;
        }
        EmailVerification verification = verificationMapper.findByToken(token);
        return verification == null ? null : verification.getMemberId();
    }

    /**
     * 이메일 인증을 마쳤는지. 예매·응모·펀딩 개설 전에 확인한다 (DB 기준).
     */
    public boolean isVerified(Long memberId) {
        Member member = memberMapper.findById(memberId);
        return member != null && member.isEmailVerified();
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * 초 단위로 내린 서버 시각. DATETIME(0) 컬럼은 소수 초를 반올림하므로,
     * 그대로 넘기면 "지금 만료"시킨 토큰이 최대 1초 동안 살아 있다.
     */
    private LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
