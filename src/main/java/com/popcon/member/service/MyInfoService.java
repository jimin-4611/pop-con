package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.EmailVerification;
import com.popcon.member.domain.Member;
import com.popcon.member.dto.MyInfoDtos.EmailChange;
import com.popcon.member.dto.MyInfoDtos.LinkedSocial;
import com.popcon.member.dto.MyInfoDtos.MyProfile;
import com.popcon.member.dto.MyInfoDtos.PasswordChange;
import com.popcon.member.dto.MyInfoDtos.ProfileUpdate;
import com.popcon.member.dto.MyInfoDtos.Withdrawal;
import com.popcon.member.mapper.EmailVerificationMapper;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSocialMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * [M-05] 내 정보 조회·수정, 이메일 변경(재인증), 비밀번호 변경, 탈퇴.
 * 모든 변경은 로그인한 본인(memberId)만 한다. 컨트롤러는 세션의 회원 ID만 넘긴다.
 */
@Service
public class MyInfoService {

    /** 소셜 전용 회원이 탈퇴할 때 입력하는 확인 문구 */
    public static final String WITHDRAW_CONFIRM_TEXT = "탈퇴합니다";
    /**
     * 탈퇴 회원의 닉네임 (nickname은 NOT NULL, 리뷰·결산 표시용).
     * TODO(확인 필요): 탈퇴 회원 표시 이름. 설계서에 정해진 값이 없다
     */
    static final String WITHDRAWN_NICKNAME = "탈퇴한 회원";
    /** 탈퇴로 정리한 관계자 신청(PENDING → REJECTED)의 반려 사유 */
    static final String WITHDRAWN_PARTNER_REQUEST_REASON = "회원 탈퇴로 신청이 취소되었습니다.";
    /** 같은 계정의 탈퇴 요청이 동시에 들어와 다른 요청이 먼저 처리한 경우 */
    static final String ALREADY_WITHDRAWN_MESSAGE =
            "이미 처리된 탈퇴 요청이에요. 탈퇴가 끝났거나 계정 상태가 바뀌었으니 새로고침해 주세요.";

    /** SignupForm과 같은 형식 규칙 */
    private static final Pattern PHONE = Pattern.compile("^01[016789][0-9]{7,8}$");
    private static final int NICKNAME_MAX = 30;

    private final MemberMapper memberMapper;
    private final MemberSocialMapper socialMapper;
    private final EmailVerificationMapper verificationMapper;
    private final EmailVerificationService verificationService;
    private final PartnerRequestMapper partnerRequestMapper;
    private final PasswordEncoder passwordEncoder;

    public MyInfoService(MemberMapper memberMapper, MemberSocialMapper socialMapper,
                         EmailVerificationMapper verificationMapper, EmailVerificationService verificationService,
                         PartnerRequestMapper partnerRequestMapper, PasswordEncoder passwordEncoder) {
        this.memberMapper = memberMapper;
        this.socialMapper = socialMapper;
        this.verificationMapper = verificationMapper;
        this.verificationService = verificationService;
        this.partnerRequestMapper = partnerRequestMapper;
        this.passwordEncoder = passwordEncoder;
    }

    public MyProfile profile(long memberId) {
        Member m = activeOrSuspended(memberId);
        return new MyProfile(m.getLoginId(), m.getName(), m.getNickname(), m.getEmail(), m.isEmailVerified(),
                m.getPhone(), m.getBirthDate(), m.getGender(), m.isMarketingAgreed(), m.getPassword() != null,
                m.getRole(), m.getStatus(), m.getCreatedAt(),
                socialMapper.findByMemberId(memberId).stream()
                        .map(s -> new LinkedSocial(s.getProvider(), s.getProviderEmail(), s.getConnectedAt(),
                                s.getLastLoginAt()))
                        .toList());
    }

    /** 닉네임·휴대폰·마케팅 수신 동의. 비워 보낸 값(null)은 그대로 둔다 */
    @Transactional
    public MyProfile updateProfile(long memberId, ProfileUpdate request) {
        Member m = active(memberId);
        String nickname = request.nickname() == null ? m.getNickname() : request.nickname().trim();
        if (nickname.isEmpty() || nickname.length() > NICKNAME_MAX) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "nickname", "닉네임은 1~30자로 입력하세요.");
        }
        String phone = request.phone() == null ? m.getPhone() : request.phone().replaceAll("[^0-9]", "");
        if (request.phone() != null && !PHONE.matcher(phone).matches()) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "phone",
                    "휴대폰 번호를 정확히 입력하세요. (예: 010-1234-5678)");
        }
        boolean marketing = request.marketingAgreed() == null ? m.isMarketingAgreed() : request.marketingAgreed();
        if (memberMapper.updateProfile(memberId, nickname, phone, marketing) == 0) {
            throw new MyAccountException(HttpStatus.CONFLICT, "정보를 저장하지 못했어요. 다시 시도해 주세요.");
        }
        return profile(memberId);
    }

    /**
     * 이메일 변경. 바꾸면 인증 전 상태가 되어(email_verified = 0) 예매·응모 전에 새 주소로 다시 인증해야 한다.
     * 비밀번호가 있는 회원은 현재 비밀번호를 확인한다 (세션만 훔친 사람이 계정을 가져가지 못하게).
     */
    @Transactional
    public MyProfile changeEmail(long memberId, EmailChange request) {
        Member m = active(memberId);
        String email = request.email() == null ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        String formatError = MemberFormat.emailError(email);
        if (formatError != null) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "email", formatError);
        }
        if (email.equals(m.getEmail())) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "email", "지금 쓰는 이메일과 같아요.");
        }
        checkCurrentPassword(m, request.currentPassword());
        if (verificationService.isResendTooSoon(memberId)) {
            throw new MyAccountException(HttpStatus.TOO_MANY_REQUESTS, "email",
                    "방금 인증 메일을 보냈어요. " + Policy.EMAIL_RESEND_COOLDOWN_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        if (memberMapper.existsByEmail(email)) {
            throw new MyAccountException(HttpStatus.CONFLICT, "email", "이미 가입된 이메일입니다.");
        }
        try {
            if (memberMapper.updateEmail(memberId, email) == 0) {
                throw new MyAccountException(HttpStatus.CONFLICT, "정보를 저장하지 못했어요. 다시 시도해 주세요.");
            }
        } catch (DuplicateKeyException e) {
            throw new MyAccountException(HttpStatus.CONFLICT, "email", "이미 가입된 이메일입니다.");
        }
        m.setEmail(email);
        m.setEmailVerified(false);
        // 이전 주소로 보낸 비밀번호 재설정 링크는 이제 내 주소가 아니므로 쓰지 못하게 한다
        verificationMapper.expireUnused(memberId, EmailVerification.RESET, now());
        verificationService.issueEmailChangeVerification(m);
        return profile(memberId);
    }

    /** 비밀번호 변경. 비밀번호로 로그인하는 회원만 (소셜 전용 회원은 비밀번호가 없다) */
    @Transactional
    public void changePassword(long memberId, PasswordChange request) {
        Member m = active(memberId);
        if (m.getPassword() == null) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST,
                    "소셜 계정으로 가입한 회원은 비밀번호가 없어요. 소셜 로그인을 이용해 주세요.");
        }
        checkCurrentPassword(m, request.currentPassword());
        String next = request.newPassword();
        if (!PasswordRule.isStrong(next)) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "newPassword", PasswordRule.messageFor(next));
        }
        if (!next.equals(request.newPasswordConfirm())) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "newPasswordConfirm", "새 비밀번호가 서로 다릅니다.");
        }
        if (passwordEncoder.matches(next, m.getPassword())) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "newPassword", "지금 비밀번호와 다른 비밀번호를 입력하세요.");
        }
        if (memberMapper.updatePassword(memberId, passwordEncoder.encode(next)) == 0) {
            throw new MyAccountException(HttpStatus.CONFLICT, "비밀번호를 바꾸지 못했어요. 다시 시도해 주세요.");
        }
        // 비밀번호를 바꿨으니 받아 둔 재설정 링크는 쓰지 못하게 한다
        verificationMapper.expireUnused(memberId, EmailVerification.RESET, now());
        // 다른 기기의 로그인 세션은 커밋 뒤 MyInfoApiController가 끊는다 (SessionEpochService, 바꾼 브라우저는 유지)
    }

    /**
     * 탈퇴. 아직 끝나지 않은 행사의 티켓(사용 가능·양도 중)이나 받는 중인 양도가 있으면 막는다.
     * 탈퇴하면 개인정보 컬럼을 비우고(status = WITHDRAWN), 소셜 연결과 남은 인증·재설정 링크도 지운다.
     * 심사 중인 관계자 신청은 반려로 정리한다 (탈퇴 회원이 승인되지 않게, A-03).
     * 예매·결제 기록(reservation, payment)은 정산·분쟁 대비로 그대로 둔다.
     */
    @Transactional
    public void withdraw(long memberId, Withdrawal request) {
        Member m = active(memberId);
        if ("ROLE_ADMIN".equals(m.getRole())) {
            // TODO(확인 필요): 관리자 계정 탈퇴 정책 (마지막 관리자 보호 등). 지금은 막는다
            throw new MyAccountException(HttpStatus.FORBIDDEN, "관리자 계정은 탈퇴할 수 없어요.");
        }
        if (m.getPassword() != null) {
            checkCurrentPassword(m, request.currentPassword());
        } else if (!WITHDRAW_CONFIRM_TEXT.equals(request.confirmText() == null ? null : request.confirmText().trim())) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "confirmText",
                    "확인 문구 '" + WITHDRAW_CONFIRM_TEXT + "'를 정확히 입력하세요.");
        }
        LocalDateTime now = now();
        int tickets = memberMapper.countUpcomingTickets(memberId, now);
        if (tickets > 0) {
            throw new MyAccountException(HttpStatus.CONFLICT, "관람 예정인 티켓이 " + tickets
                    + "장 있어요. 공연이 끝나거나 예매를 취소한 뒤에 탈퇴할 수 있어요.");
        }
        if (memberMapper.countActiveIncomingTransfers(memberId) > 0) {
            throw new MyAccountException(HttpStatus.CONFLICT,
                    "받는 중인 양도가 있어요. 양도를 거절하거나 마친 뒤에 탈퇴할 수 있어요.");
        }
        // TODO(확인 필요): 대기열(waitlist)·추첨 응모(lottery_entry)·펀딩 참여·숙소 예약·관계자 행사가 남아 있을 때의
        //                  탈퇴 처리. 다른 파트 기능이 생기면 여기서 함께 막거나 정리한다.
        // TODO(확인 필요): 탈퇴와 동시에 들어온 예매(결제 완료 직전)는 막지 못한다. 예매 쪽에서 회원 상태를 다시 보는지 확인
        if (memberMapper.updateWithdrawn(memberId, WITHDRAWN_NICKNAME, now) == 0) {
            // 위에서 ACTIVE를 확인했으니, 0행이면 그사이 다른 요청(동시에 누른 탈퇴, 정지)이 먼저 상태를 바꾼 것이다
            throw new MyAccountException(HttpStatus.CONFLICT, ALREADY_WITHDRAWN_MESSAGE);
        }
        socialMapper.deleteByMemberId(memberId);
        verificationMapper.expireUnused(memberId, EmailVerification.SIGNUP, now);
        verificationMapper.expireUnused(memberId, EmailVerification.RESET, now);
        partnerRequestMapper.rejectPendingByMember(memberId, WITHDRAWN_PARTNER_REQUEST_REASON, now);
    }

    private void checkCurrentPassword(Member m, String currentPassword) {
        if (m.getPassword() == null) {
            return; // 소셜 전용 회원: 비밀번호가 없다
        }
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "currentPassword", "현재 비밀번호를 입력하세요.");
        }
        if (!passwordEncoder.matches(currentPassword, m.getPassword())) {
            // TODO(확인 필요): 현재 비밀번호 확인 실패도 로그인 실패 횟수(5회 잠금)에 넣을지
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "currentPassword", "현재 비밀번호가 맞지 않아요.");
        }
    }

    /** 바꾸는 요청: ACTIVE만 (정지 회원은 인터셉터가 먼저 막지만 서비스에서도 다시 본다) */
    private Member active(long memberId) {
        Member m = activeOrSuspended(memberId);
        if (!"ACTIVE".equals(m.getStatus())) {
            throw new MyAccountException(HttpStatus.FORBIDDEN, "이용이 제한된 계정은 정보를 바꿀 수 없어요.");
        }
        return m;
    }

    private Member activeOrSuspended(long memberId) {
        Member m = memberMapper.findById(memberId);
        if (m == null || "WITHDRAWN".equals(m.getStatus())) {
            throw new MyAccountException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        return m;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
