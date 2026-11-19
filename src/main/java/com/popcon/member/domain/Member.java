package com.popcon.member.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** member 테이블 */
public class Member {

    private Long memberId;
    private String loginId;
    private String password;
    private String name;
    private String nickname;
    private String email;
    private boolean emailVerified;
    private String role;
    private String status;
    private int failCount;
    private LocalDateTime lockedUntil;
    private LocalDateTime waitlistBannedUntil;
    private LocalDateTime lastLoginAt;
    private LocalDateTime withdrawnAt;
    /** [M-01] 휴대폰 번호 (숫자만). 본인인증은 하지 않는다. 탈퇴 시 NULL */
    private String phone;
    /** [M-01] 생년월일. 탈퇴 시 NULL */
    private LocalDate birthDate;
    /** [M-01] 성별 M / F. 탈퇴 시 NULL */
    private String gender;
    /** [M-01] 필수 약관 전체 동의 시각 */
    private LocalDateTime termsAgreedAt;
    /** [M-01] 마케팅 수신 동의 (선택) */
    private boolean marketingAgreed;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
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
    public int getFailCount() { return failCount; }
    public void setFailCount(int failCount) { this.failCount = failCount; }
    public LocalDateTime getLockedUntil() { return lockedUntil; }
    public void setLockedUntil(LocalDateTime lockedUntil) { this.lockedUntil = lockedUntil; }
    public LocalDateTime getWaitlistBannedUntil() { return waitlistBannedUntil; }
    public void setWaitlistBannedUntil(LocalDateTime waitlistBannedUntil) { this.waitlistBannedUntil = waitlistBannedUntil; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
    public LocalDateTime getWithdrawnAt() { return withdrawnAt; }
    public void setWithdrawnAt(LocalDateTime withdrawnAt) { this.withdrawnAt = withdrawnAt; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public LocalDate getBirthDate() { return birthDate; }
    public void setBirthDate(LocalDate birthDate) { this.birthDate = birthDate; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public LocalDateTime getTermsAgreedAt() { return termsAgreedAt; }
    public void setTermsAgreedAt(LocalDateTime termsAgreedAt) { this.termsAgreedAt = termsAgreedAt; }
    public boolean isMarketingAgreed() { return marketingAgreed; }
    public void setMarketingAgreed(boolean marketingAgreed) { this.marketingAgreed = marketingAgreed; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
