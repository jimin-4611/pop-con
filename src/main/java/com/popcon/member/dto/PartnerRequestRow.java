package com.popcon.member.dto;

import java.time.LocalDateTime;

/** [A-03] 관계자 신청 목록 한 줄. partnerTypes는 신청한 유형(쉼표 구분) */
public class PartnerRequestRow {

    private Long requestId;
    private Long memberId;
    private String loginId;
    private String name;
    private String nickname;
    private String email;
    private String memberStatus;
    private String organization;
    private String contact;
    private String bizNo;
    private String introduction;
    /** [M-08] 회원가입 때 받은 주최사 정보 */
    private String managerName;
    private String contactEmail;
    private String plannedEventName;
    private Integer expectedDailyVisitors;
    private String status;
    private String rejectReason;
    private String partnerTypes;
    private String reviewerNickname;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;

    public Long getRequestId() { return requestId; }
    public void setRequestId(Long requestId) { this.requestId = requestId; }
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
    public String getMemberStatus() { return memberStatus; }
    public void setMemberStatus(String memberStatus) { this.memberStatus = memberStatus; }
    public String getOrganization() { return organization; }
    public void setOrganization(String organization) { this.organization = organization; }
    public String getContact() { return contact; }
    public void setContact(String contact) { this.contact = contact; }
    public String getBizNo() { return bizNo; }
    public void setBizNo(String bizNo) { this.bizNo = bizNo; }
    public String getIntroduction() { return introduction; }
    public void setIntroduction(String introduction) { this.introduction = introduction; }
    public String getManagerName() { return managerName; }
    public void setManagerName(String managerName) { this.managerName = managerName; }
    public String getContactEmail() { return contactEmail; }
    public void setContactEmail(String contactEmail) { this.contactEmail = contactEmail; }
    public String getPlannedEventName() { return plannedEventName; }
    public void setPlannedEventName(String plannedEventName) { this.plannedEventName = plannedEventName; }
    public Integer getExpectedDailyVisitors() { return expectedDailyVisitors; }
    public void setExpectedDailyVisitors(Integer expectedDailyVisitors) { this.expectedDailyVisitors = expectedDailyVisitors; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public String getPartnerTypes() { return partnerTypes; }
    public void setPartnerTypes(String partnerTypes) { this.partnerTypes = partnerTypes; }
    public String getReviewerNickname() { return reviewerNickname; }
    public void setReviewerNickname(String reviewerNickname) { this.reviewerNickname = reviewerNickname; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
