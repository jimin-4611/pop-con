package com.popcon.member.dto;

import java.time.LocalDateTime;

/**
 * 관리자 처리 이력 한 줄. member_suspension(정지·해제)과 partner_request(승인·반려)를 시간순으로 합친 것.
 * type: SUSPEND / RELEASE / PARTNER_APPROVED / PARTNER_REJECTED
 */
public class AdminActivityRow {

    private String type;
    private Long targetMemberId;
    private String targetNickname;
    /** 관계자 신청일 때 소속(단체명) */
    private String organization;
    /** 정지·해제 사유 또는 반려 사유 */
    private String reason;
    private String adminNickname;
    private LocalDateTime actedAt;

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Long getTargetMemberId() { return targetMemberId; }
    public void setTargetMemberId(Long targetMemberId) { this.targetMemberId = targetMemberId; }
    public String getTargetNickname() { return targetNickname; }
    public void setTargetNickname(String targetNickname) { this.targetNickname = targetNickname; }
    public String getOrganization() { return organization; }
    public void setOrganization(String organization) { this.organization = organization; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getAdminNickname() { return adminNickname; }
    public void setAdminNickname(String adminNickname) { this.adminNickname = adminNickname; }
    public LocalDateTime getActedAt() { return actedAt; }
    public void setActedAt(LocalDateTime actedAt) { this.actedAt = actedAt; }
}
