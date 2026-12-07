package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.MemberSocial;
import com.popcon.member.dto.SocialProfileForm;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.security.SocialProfile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * [M-09] 소셜 로그인·가입.
 * <ul>
 *   <li>이미 연결된 소셜 계정이면 그 회원으로 로그인</li>
 *   <li>처음이면 회원(member)과 연결(member_social)을 같은 트랜잭션에서 만든다</li>
 *   <li>같은 이메일의 일반 회원이 있으면 자동으로 합치지 않는다 (남의 계정 가로채기 방지)</li>
 *   <li>가입 직후에는 약관 동의·휴대폰 등이 비어 있다. 화면이 추가 정보를 받아 completeProfile로 채운다</li>
 *   <li>[M-05] 로그인한 회원은 내 정보에서 소셜 계정을 연결·해제한다 (link, unlink)</li>
 * </ul>
 */
@Service
public class SocialLoginService {

    /** 자동으로 만드는 아이디: 서비스 이름 + 영문 소문자·숫자 8자 (아이디 규칙: 영문·숫자 4~20자) */
    private static final int LOGIN_ID_RANDOM_LENGTH = 8;
    private static final int LOGIN_ID_MAX_TRY = 5;
    private static final String ALNUM = "abcdefghijklmnopqrstuvwxyz0123456789";
    /** member.nickname varchar(30), member.name varchar(50) */
    private static final int NICKNAME_MAX = 30;
    private static final int NAME_MAX = 50;

    private final MemberMapper memberMapper;
    private final MemberSocialMapper socialMapper;
    private final EmailVerificationMapper verificationMapper;
    private final EmailVerificationService emailVerificationService;
    private final SecureRandom random = new SecureRandom();

    public SocialLoginService(MemberMapper memberMapper, MemberSocialMapper socialMapper,
                              EmailVerificationMapper verificationMapper,
                              EmailVerificationService emailVerificationService) {
        this.memberMapper = memberMapper;
        this.socialMapper = socialMapper;
        this.verificationMapper = verificationMapper;
        this.emailVerificationService = emailVerificationService;
    }

    /** 이 소셜 계정이 이미 우리 회원과 연결돼 있는지 (가입·로그인 확인 질문용) */
    public boolean isLinked(SocialProfile profile) {
        return profile.providerUserId() != null
                && socialMapper.findByProviderUser(profile.provider(), profile.providerUserId()) != null;
    }

    /**
     * 소셜 계정으로 로그인한다. 처음이면 가입까지 한다.
     *
     * @return 로그인할 회원
     * @throws SocialLoginException 로그인할 수 없는 경우 (사용자에게 보여 줄 문구)
     * @throws DuplicateKeyException 같은 소셜 계정으로 동시에 가입한 경우. 호출한 쪽이 한 번 다시 부른다
     */
    @Transactional
    public Member loginOrSignup(SocialProfile profile) {
        if (profile.providerUserId() == null) {
            throw new SocialLoginException("소셜 계정 정보를 받지 못했어요. 다시 시도해 주세요.");
        }
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        String email = profile.email() == null ? null : profile.email().toLowerCase(Locale.ROOT);

        MemberSocial linked = socialMapper.findByProviderUser(profile.provider(), profile.providerUserId());
        if (linked != null) {
            Member member = memberMapper.findById(linked.getMemberId());
            if (member == null || "WITHDRAWN".equals(member.getStatus())) {
                throw new SocialLoginException("탈퇴했거나 사용할 수 없는 계정입니다.");
            }
            socialMapper.updateLastLogin(linked.getSocialId(), email, now);
            memberMapper.updateLoginSuccess(member.getMemberId(), now);
            return member;
        }

        // 같은 이메일의 기존 회원과는 자동으로 합치지 않는다. 본인이 로그인한 뒤 내 정보에서 직접 연결한다 (link)
        if (email != null && memberMapper.existsByEmail(email)) {
            throw new SocialLoginException("이미 가입된 이메일(" + email + ")입니다. 아이디로 로그인한 뒤 "
                    + "내 정보에서 소셜 계정을 연결해 주세요.");
        }

        Member member = newMember(profile, email, now);
        insertWithUniqueLoginId(member, profile.provider());

        MemberSocial social = new MemberSocial();
        social.setMemberId(member.getMemberId());
        social.setProvider(profile.provider());
        social.setProviderUserId(profile.providerUserId());
        social.setProviderEmail(email);
        social.setLastLoginAt(now);
        socialMapper.insert(social);

        // 소셜 서비스가 확인하지 않은 이메일은 우리 인증 메일로 확인한다 (커밋 후 발송, M-10)
        if (email != null && !member.isEmailVerified()) {
            emailVerificationService.issueSignupVerification(member);
        }
        memberMapper.updateLoginSuccess(member.getMemberId(), now);
        return memberMapper.findById(member.getMemberId());
    }

    private Member newMember(SocialProfile profile, String email, LocalDateTime now) {
        String nickname = cut(firstNonNull(profile.nickname(), profile.name()), NICKNAME_MAX);
        if (nickname == null) {
            nickname = "팝콘회원" + randomText(4);
        }
        Member member = new Member();
        member.setName(cut(firstNonNull(profile.name(), nickname), NAME_MAX));
        member.setNickname(nickname);
        member.setEmail(email);
        member.setEmailVerified(email != null && profile.emailVerified());
        // 약관 동의(terms_agreed_at)는 비워 둔다. 로그인 직후 추가 정보 화면에서 받는다 (completeProfile)
        return member;
    }

    /**
     * 추가 정보를 받아야 하는 소셜 가입 회원인지.
     * 비밀번호가 없는(소셜 전용) 회원 중 약관 동의나 가입 필수 항목이 비어 있으면 true.
     */
    public static boolean isProfileRequired(Member m) {
        if (m == null || m.getPassword() != null || "WITHDRAWN".equals(m.getStatus())) {
            return false;
        }
        return m.getTermsAgreedAt() == null || m.getName() == null || m.getEmail() == null
                || m.getPhone() == null || m.getBirthDate() == null || m.getGender() == null;
    }

    /**
     * [M-09] 소셜 가입 회원의 추가 정보(이름·닉네임·이메일·휴대폰·생년월일·성별·약관)를 저장한다.
     * 소셜 서비스가 인증한 이메일이 있으면 그대로 두고, 아니면 입력한 이메일로 인증 메일을 보낸다 (M-10).
     *
     * @throws SocialLoginException 대상이 아니거나 이용이 제한된(ACTIVE가 아닌) 경우
     * @throws MemberService.DuplicateMemberException 이메일이 이미 쓰이는 경우
     */
    @Transactional
    public Member completeProfile(Long memberId, SocialProfileForm form) {
        Member member = memberMapper.findById(memberId);
        if (!isProfileRequired(member)) {
            throw new SocialLoginException("추가 정보를 입력할 대상이 아닙니다.");
        }
        // 정지 회원은 인터셉터가 먼저 막지만 서비스에서도 다시 본다 (AGENTS.md 7장)
        if (!"ACTIVE".equals(member.getStatus())) {
            throw new SocialLoginException("이용이 제한된 계정은 정보를 바꿀 수 없어요.");
        }
        boolean keepEmail = member.isEmailVerified() && member.getEmail() != null;
        if (!keepEmail) {
            String email = form.getEmail().trim().toLowerCase(Locale.ROOT);
            if (!email.equals(member.getEmail()) && memberMapper.existsByEmail(email)) {
                throw new MemberService.DuplicateMemberException("이미 가입된 이메일입니다.", null);
            }
            member.setEmail(email);
            member.setEmailVerified(false);
        }
        member.setName(form.getName().trim());
        member.setNickname(form.getNickname().trim());
        member.setPhone(form.getPhone());
        member.setBirthDate(form.getBirthDate());
        member.setGender(form.getGender());
        member.setTermsAgreedAt(LocalDateTime.now(Policy.ZONE).withNano(0));
        member.setMarketingAgreed(form.isAgreeMarketing());
        try {
            if (memberMapper.updateSocialProfile(member) == 0) {
                throw new SocialLoginException("추가 정보를 입력할 대상이 아닙니다.");
            }
        } catch (DuplicateKeyException e) {
            throw new MemberService.DuplicateMemberException("이미 가입된 이메일입니다.", e);
        }
        if (!member.isEmailVerified()) {
            // 이전 주소로 보낸 링크가 남아 있으면 그 링크로 새 주소까지 인증된다 (verifySignup은 받는 주소를 보지 않는다)
            verificationMapper.expireUnused(memberId, EmailVerification.SIGNUP,
                    LocalDateTime.now(Policy.ZONE).withNano(0));
            emailVerificationService.issueSignupVerification(member);
        }
        return memberMapper.findById(memberId);
    }

    /** [M-05] 소셜 계정 연결 결과 */
    public enum LinkResult { LINKED, ALREADY_LINKED }

    /**
     * [M-05][M-09] 로그인한 회원에게 소셜 계정을 연결한다 (내 정보 → 연결하기 → 소셜 동의 화면 → 여기).
     * 회원 이메일은 바꾸지 않는다. 다른 회원에 연결된 소셜 계정이면 거절한다 (가로채기 방지).
     *
     * @throws SocialLoginException 연결할 수 없는 경우 (사용자에게 보여 줄 문구)
     */
    @Transactional
    public LinkResult link(Long memberId, SocialProfile profile) {
        if (profile.providerUserId() == null) {
            throw new SocialLoginException("소셜 계정 정보를 받지 못했어요. 다시 시도해 주세요.");
        }
        Member member = memberMapper.findById(memberId);
        if (member == null || "WITHDRAWN".equals(member.getStatus())) {
            throw new SocialLoginException("탈퇴했거나 사용할 수 없는 계정입니다.");
        }
        if ("SUSPENDED".equals(member.getStatus())) {
            throw new SocialLoginException("이용이 제한된 계정은 소셜 계정을 연결할 수 없어요.");
        }
        MemberSocial existing = socialMapper.findByProviderUser(profile.provider(), profile.providerUserId());
        if (existing != null) {
            if (existing.getMemberId().equals(memberId)) {
                return LinkResult.ALREADY_LINKED;
            }
            throw new SocialLoginException("이미 다른 팝콘 계정에 연결된 " + providerName(profile.provider())
                    + " 계정이에요. 그 계정에서 연결을 끊은 뒤 다시 시도해 주세요.");
        }
        boolean sameProvider = socialMapper.findByMemberId(memberId).stream()
                .anyMatch(s -> s.getProvider().equals(profile.provider()));
        if (sameProvider) {
            throw new SocialLoginException("이미 다른 " + providerName(profile.provider())
                    + " 계정이 연결돼 있어요. 연결을 끊은 뒤 다시 시도해 주세요.");
        }
        MemberSocial social = new MemberSocial();
        social.setMemberId(memberId);
        social.setProvider(profile.provider());
        social.setProviderUserId(profile.providerUserId());
        social.setProviderEmail(profile.email() == null ? null : profile.email().toLowerCase(Locale.ROOT));
        social.setLastLoginAt(null);
        try {
            socialMapper.insert(social);
        } catch (DuplicateKeyException e) {
            // 같은 계정으로 동시에 연결한 경우. UNIQUE 키 두 개가 최종 판정한다
            throw new SocialLoginException("이미 연결된 " + providerName(profile.provider()) + " 계정이에요.");
        }
        return LinkResult.LINKED;
    }

    /**
     * [M-05] 소셜 계정 연결 해제. 로그인할 방법이 하나도 남지 않으면 막는다
     * (비밀번호가 없고 다른 소셜 연결도 없는 경우).
     *
     * @throws SocialLoginException 해제할 수 없는 경우
     */
    @Transactional
    public void unlink(Long memberId, String provider) {
        Member member = memberMapper.findById(memberId);
        if (member == null || "WITHDRAWN".equals(member.getStatus())) {
            throw new SocialLoginException("탈퇴했거나 사용할 수 없는 계정입니다.");
        }
        List<MemberSocial> links = socialMapper.findByMemberId(memberId);
        boolean linked = links.stream().anyMatch(s -> s.getProvider().equals(provider));
        if (!linked) {
            throw new SocialLoginException("연결된 " + providerName(provider) + " 계정이 없어요.");
        }
        if (member.getPassword() == null && links.size() <= 1) {
            throw new SocialLoginException("로그인할 방법이 없어져서 연결을 끊을 수 없어요. "
                    + "다른 소셜 계정을 먼저 연결해 주세요.");
        }
        // TODO(확인 필요): 소셜 서비스 쪽 연결 끊기(카카오 unlink API 등)는 호출하지 않는다. 우리 DB 연결만 지운다
        socialMapper.deleteByMemberAndProvider(memberId, provider);
    }

    /** [M-05] 이 회원에게 연결된 소셜 계정 */
    public List<MemberSocial> linkedAccounts(Long memberId) {
        return socialMapper.findByMemberId(memberId);
    }

    static String providerName(String provider) {
        if (provider == null) return "소셜";
        return switch (provider) {
            case "KAKAO" -> "카카오";
            case "NAVER" -> "네이버";
            case "GOOGLE" -> "구글";
            default -> provider;
        };
    }

    /** 아이디는 비워 두면 양도(받는 분 아이디 입력)를 쓸 수 없어서 자동으로 만든다 */
    private void insertWithUniqueLoginId(Member member, String provider) {
        String prefix = provider.toLowerCase(Locale.ROOT);
        for (int i = 0; i < LOGIN_ID_MAX_TRY; i++) {
            String loginId = prefix + randomText(LOGIN_ID_RANDOM_LENGTH);
            if (memberMapper.existsByLoginId(loginId)) {
                continue;
            }
            member.setLoginId(loginId);
            memberMapper.insertSocial(member);
            return;
        }
        throw new SocialLoginException("잠시 후 다시 시도해 주세요.");
    }

    private String randomText(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALNUM.charAt(random.nextInt(ALNUM.length())));
        }
        return sb.toString();
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }

    private static String cut(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** 사용자에게 그대로 보여 줄 문구를 담는다 */
    public static class SocialLoginException extends RuntimeException {
        public SocialLoginException(String message) {
            super(message);
        }
    }
}
