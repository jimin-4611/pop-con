package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.mail.domain.MailType;
import com.popcon.mail.service.MailService;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.MemberSocial;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.security.SessionEpochService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * [M-03] 아이디 찾기·비밀번호 재설정 (이메일).
 * <ul>
 *   <li>아이디 찾기: 가입한 이메일로 아이디를 메일로 보낸다. 화면에 아이디를 바로 보여 주지 않는다</li>
 *   <li>비밀번호 재설정: 아이디 + 이메일이 맞으면 1회용 링크(30분, email_verification.purpose = RESET)를 메일로 보낸다</li>
 *   <li>가입 여부를 알 수 없게, 요청 결과는 맞든 틀리든 같은 문구로 답한다 (화면은 {@link #REQUEST_ACCEPTED_MESSAGE})</li>
 *   <li>메일은 호출 트랜잭션 안에서 mail_outbox에 넣고, 커밋 후 발송된다 (MailService)</li>
 *   <li>같은 회원에게는 {@link Policy#EMAIL_RESEND_COOLDOWN_SECONDS}초에 한 통만 보낸다 (메일 폭탄 방지)</li>
 * </ul>
 * IP별 요청 횟수 제한(여러 이메일을 번갈아 넣는 경우)은 AccountRecoveryApiController가 ClientIpLimiter로 한다.
 */
@Service
public class AccountRecoveryService {

    public static final String REQUEST_ACCEPTED_MESSAGE =
            "입력한 정보와 일치하는 계정이 있으면 메일을 보냈어요. 메일함(스팸함 포함)을 확인해 주세요.";

    private static final Pattern TOKEN_PATTERN = Pattern.compile("^[0-9a-f]{64}$");
    private static final int TOKEN_BYTES = 32;
    /** 메일 속 provider 표시 이름 */
    private static final Map<String, String> PROVIDER_NAMES = Map.of("KAKAO", "카카오", "NAVER", "네이버", "GOOGLE", "구글");

    private final MemberMapper memberMapper;
    private final MemberSocialMapper socialMapper;
    private final EmailVerificationMapper verificationMapper;
    private final MailService mailService;
    private final PasswordEncoder passwordEncoder;
    private final SessionEpochService sessionEpochs;
    private final String baseUrl;
    private final String frontendPath;
    private final SecureRandom random = new SecureRandom();

    public AccountRecoveryService(MemberMapper memberMapper, MemberSocialMapper socialMapper,
                                  EmailVerificationMapper verificationMapper, MailService mailService,
                                  PasswordEncoder passwordEncoder, SessionEpochService sessionEpochs,
                                  @Value("${popcon.base-url}") String baseUrl,
                                  @Value("${popcon.frontend-path:/popspot/index.html}") String frontendPath) {
        this.memberMapper = memberMapper;
        this.socialMapper = socialMapper;
        this.verificationMapper = verificationMapper;
        this.mailService = mailService;
        this.passwordEncoder = passwordEncoder;
        this.sessionEpochs = sessionEpochs;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.frontendPath = frontendPath;
    }

    /** 재설정 링크 확인 결과 */
    public enum TokenStatus { VALID, EXPIRED, INVALID }

    /** 비밀번호 재설정 결과 */
    public enum ResetResult { DONE, EXPIRED, INVALID, WEAK_PASSWORD }

    /**
     * 아이디 찾기 메일. 이메일이 없거나, 방금 보냈으면 조용히 넘어간다 (결과는 항상 같은 문구).
     * 소셜 전용 회원에게는 연결된 소셜 서비스로 로그인하라고 알려 준다.
     */
    @Transactional
    public void sendLoginIdMail(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        if (email == null) {
            return;
        }
        Member member = memberMapper.findActiveByEmail(email);
        if (member == null || member.getLoginId() == null || isTooSoon(member.getMemberId(), MailType.FIND_ID)) {
            return;
        }
        String socialNames = socialMapper.findByMemberId(member.getMemberId()).stream()
                .map(MemberSocial::getProvider)
                .map(p -> PROVIDER_NAMES.getOrDefault(p, p))
                .collect(Collectors.joining(", "));
        String loginGuide = member.getPassword() != null
                ? "아이디와 비밀번호로 로그인할 수 있어요."
                : socialNames + " 계정으로 가입한 회원이에요. " + socialNames + " 로그인 버튼으로 로그인해 주세요.";
        if (member.getPassword() != null && !socialNames.isEmpty()) {
            loginGuide += " 연결된 " + socialNames + " 계정으로도 로그인할 수 있어요.";
        }
        mailService.enqueue(member.getMemberId(), email, MailType.FIND_ID,
                "[팝콘] 가입한 아이디를 알려 드려요",
                "mail/find-id",
                Map.of("nickname", member.getNickname(),
                       "loginId", member.getLoginId(),
                       "guide", loginGuide,
                       "link", baseUrl + frontendPath + "?auth=login"));
    }

    /**
     * 비밀번호 재설정 링크 메일. 아이디와 이메일이 같은 회원일 때만 보낸다.
     * 소셜 전용 회원(비밀번호 없음)은 보내지 않는다. 비밀번호를 새로 만들면 추가 정보 입력(M-09)을 건너뛸 수 있어서다.
     * 이전에 보낸 재설정 링크는 무효가 된다.
     */
    @Transactional
    public void sendPasswordResetMail(String rawLoginId, String rawEmail) {
        String loginId = rawLoginId == null ? "" : rawLoginId.trim();
        String email = normalizeEmail(rawEmail);
        if (loginId.isEmpty() || email == null) {
            return;
        }
        Member member = memberMapper.findByLoginId(loginId);
        if (member == null || "WITHDRAWN".equals(member.getStatus()) || member.getPassword() == null
                || !email.equals(member.getEmail())) {
            return;
        }
        LocalDateTime now = now();
        LocalDateTime latest = verificationMapper.findLatestCreatedAt(member.getMemberId(), EmailVerification.RESET);
        if (latest != null && latest.plusSeconds(Policy.EMAIL_RESEND_COOLDOWN_SECONDS).isAfter(now)) {
            return;
        }
        verificationMapper.expireUnused(member.getMemberId(), EmailVerification.RESET, now);

        String token = newToken();
        EmailVerification verification = new EmailVerification();
        verification.setMemberId(member.getMemberId());
        verification.setToken(token);
        verification.setPurpose(EmailVerification.RESET);
        verification.setExpiresAt(now.plusMinutes(Policy.EMAIL_TOKEN_MINUTES));
        verificationMapper.insert(verification);

        mailService.enqueue(member.getMemberId(), email, MailType.PASSWORD_RESET,
                "[팝콘] 비밀번호 재설정 안내",
                "mail/password-reset",
                Map.of("nickname", member.getNickname(),
                       "link", baseUrl + frontendPath + "?resetToken=" + token,
                       "minutes", Policy.EMAIL_TOKEN_MINUTES));
    }

    /** 화면이 새 비밀번호 입력 칸을 보여 주기 전에 링크가 쓸 수 있는지 본다 (토큰을 쓰지 않는다) */
    public TokenStatus checkResetToken(String token) {
        EmailVerification v = findResetToken(token);
        if (v == null || v.getUsedAt() != null || !isResettable(memberMapper.findById(v.getMemberId()))) {
            return TokenStatus.INVALID;
        }
        return v.getExpiresAt().isAfter(now()) ? TokenStatus.VALID : TokenStatus.EXPIRED;
    }

    /**
     * 링크로 비밀번호를 바꾼다. 토큰 사용 처리는 조건부 UPDATE 한 번이라 같은 링크로 두 번 바꿀 수 없다.
     * 바꾸면 로그인 잠금도 풀린다 (updatePassword).
     * 바꾸기 전에 로그인해 둔 세션(다른 기기 포함)은 커밋 뒤 모두 끊긴다. 화면도 "새 비밀번호로 로그인해 주세요"라고 안내한다.
     */
    @Transactional
    public ResetResult resetPassword(String token, String newPassword) {
        if (!PasswordRule.isStrong(newPassword)) {
            return ResetResult.WEAK_PASSWORD;
        }
        EmailVerification v = findResetToken(token);
        if (v == null || v.getUsedAt() != null) {
            return ResetResult.INVALID;
        }
        Member member = memberMapper.findById(v.getMemberId());
        if (!isResettable(member)) {
            return ResetResult.INVALID;
        }
        LocalDateTime now = now();
        if (!v.getExpiresAt().isAfter(now)) {
            return ResetResult.EXPIRED;
        }
        if (verificationMapper.markUsed(v.getVerificationId(), now) == 0) {
            return ResetResult.INVALID;
        }
        if (memberMapper.updatePassword(member.getMemberId(), passwordEncoder.encode(newPassword)) == 0) {
            throw new IllegalStateException("비밀번호를 바꾸지 못했습니다: member " + member.getMemberId());
        }
        // 세션 목록 저장소가 없어, 기준 시각(세션 에포크)을 적어 그 전에 로그인한 세션을 다음 요청에서 끊는다 (커밋 후)
        sessionEpochs.revokeAfterCommit(member.getMemberId());
        return ResetResult.DONE;
    }

    private EmailVerification findResetToken(String token) {
        if (token == null || !TOKEN_PATTERN.matcher(token).matches()) {
            return null;
        }
        EmailVerification v = verificationMapper.findByToken(token);
        return v != null && EmailVerification.RESET.equals(v.getPurpose()) ? v : null;
    }

    private static boolean isResettable(Member member) {
        return member != null && !"WITHDRAWN".equals(member.getStatus()) && member.getPassword() != null;
    }

    private boolean isTooSoon(Long memberId, String mailType) {
        LocalDateTime latest = memberMapper.findLatestMailCreatedAt(memberId, mailType);
        return latest != null && latest.plusSeconds(Policy.EMAIL_RESEND_COOLDOWN_SECONDS).isAfter(now());
    }

    static String normalizeEmail(String raw) {
        if (raw == null) return null;
        String email = raw.trim().toLowerCase(Locale.ROOT);
        return email.isEmpty() || email.length() > 100 || !email.contains("@") ? null : email;
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** DATETIME(0) 컬럼과 비교하므로 초 단위로 내린다 (EmailVerificationService와 같은 이유) */
    private LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
