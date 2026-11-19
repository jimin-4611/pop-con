package com.popcon.member.dto;

import java.time.LocalDateTime;

/** [A-02] 계정 정지·해제 이력 한 줄 (member_suspension + 처리 관리자 닉네임) */
public class SuspensionHistoryRow {

    private Long suspensionId;
    private String action;
    private String reason;
    private String adminNickname;
    private LocalDateTime createdAt;

    public Long getSuspensionId() { return suspensionId; }
    public void setSuspensionId(Long suspensionId) { this.suspensionId = suspensionId; }
    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public String getAdminNickname() { return adminNickname; }
    public void setAdminNickname(String adminNickname) { this.adminNickname = adminNickname; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
