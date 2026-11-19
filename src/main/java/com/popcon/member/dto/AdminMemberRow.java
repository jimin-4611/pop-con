package com.popcon.member.dto;

import java.time.LocalDateTime;

/** [A-02] 관리자 회원 목록 한 줄. partnerTypes는 승인된 관계자 유형(쉼표 구분, 없으면 null) */
public class AdminMemberRow {

    private Long memberId;
    private String loginId;
    private String name;
    private String nickname;
    private String email;
    private boolean emailVerified;
    private String role;
    private String status;
    private String partnerTypes;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public boolean isEmailVerified() { return emailVerified; }
    public void setEmailVerified(boolean emailVerified) { this.emailVerified = emailVerified; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getPartnerTypes() { return partnerTypes; }
    public void setPartnerTypes(String partnerTypes) { this.partnerTypes = partnerTypes; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
