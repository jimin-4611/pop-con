package com.popcon.member.domain;

import java.time.LocalDateTime;

/** [M-09] member_social 테이블. 회원과 소셜 계정의 연결 (회원·서비스당 1건) */
public class MemberSocial {

    private Long socialId;
    private Long memberId;
    /** KAKAO / NAVER / GOOGLE */
    private String provider;
    private String providerUserId;
    private String providerEmail;
    private LocalDateTime connectedAt;
    private LocalDateTime lastLoginAt;

    public Long getSocialId() { return socialId; }
    public void setSocialId(Long socialId) { this.socialId = socialId; }
    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderUserId() { return providerUserId; }
    public void setProviderUserId(String providerUserId) { this.providerUserId = providerUserId; }
    public String getProviderEmail() { return providerEmail; }
    public void setProviderEmail(String providerEmail) { this.providerEmail = providerEmail; }
    public LocalDateTime getConnectedAt() { return connectedAt; }
    public void setConnectedAt(LocalDateTime connectedAt) { this.connectedAt = connectedAt; }
    public LocalDateTime getLastLoginAt() { return lastLoginAt; }
    public void setLastLoginAt(LocalDateTime lastLoginAt) { this.lastLoginAt = lastLoginAt; }
}
