package com.popcon.member.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** [M-05] 내 정보 화면 요청·응답 */
public final class MyInfoDtos {

    private MyInfoDtos() {
    }

    /** 내 정보. 비밀번호 해시 등 화면에 필요 없는 값은 담지 않는다 */
    public record MyProfile(String loginId, String name, String nickname, String email, boolean emailVerified,
                            String phone, LocalDate birthDate, String gender, boolean marketingAgreed,
                            /* 비밀번호로 로그인하는 회원이면 true (소셜 전용 회원은 false) */
                            boolean hasPassword, String role, String status, LocalDateTime createdAt,
                            List<LinkedSocial> socialAccounts) {
    }

    /** 연결된 소셜 계정. provider: KAKAO / NAVER / GOOGLE */
    public record LinkedSocial(String provider, String providerEmail, LocalDateTime connectedAt,
                               LocalDateTime lastLoginAt) {
    }

    /** 닉네임·휴대폰·마케팅 수신 동의 변경 */
    public record ProfileUpdate(String nickname, String phone, Boolean marketingAgreed) {
    }

    /** 이메일 변경. 비밀번호가 있는 회원은 현재 비밀번호를 같이 보낸다 */
    public record EmailChange(String email, String currentPassword) {
    }

    /** 비밀번호 변경 */
    public record PasswordChange(String currentPassword, String newPassword, String newPasswordConfirm) {
    }

    /** 탈퇴. 비밀번호가 있는 회원은 현재 비밀번호, 소셜 전용 회원은 확인 문구를 보낸다 */
    public record Withdrawal(String currentPassword, String confirmText) {
    }

    /**
     * [M-08] 내 관계자 신청 현황.
     * approvedTypes: 승인받은 유형(member_partner_type), requestableTypes: 아직 없는 유형,
     * canApply가 false면 applyBlockedReason에 이유가 있다. latest: 가장 최근 신청 (없으면 null)
     */
    public record MyPartnerStatus(List<PartnerTypeRow> approvedTypes, List<String> requestableTypes,
                                  boolean canApply, String applyBlockedReason, MyPartnerRequest latest) {
    }

    /** [M-08] 가장 최근 관계자 신청. status: PENDING / APPROVED / REJECTED, types: 신청한 유형 */
    public record MyPartnerRequest(Long requestId, String status, List<String> types, String rejectReason,
                                   LocalDateTime requestedAt, LocalDateTime reviewedAt,
                                   String organization, String managerName, String contactEmail, String contact,
                                   String plannedEventName, Integer expectedDailyVisitors, String introduction) {
    }
}
