package com.popcon.member.domain;

import java.time.LocalDateTime;

/** partner_request 테이블 (M-08 관계자 전환 신청, A-03 승인·반려) */
public class PartnerRequest {

    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";

    /** partner_request_type.partner_type */
    public static final String TYPE_ORGANIZER = "ORGANIZER";
    public static final String TYPE_STAY = "STAY";
    public static final String TYPE_SELLER = "SELLER";

    private Long requestId;
    private Long memberId;
    /** 소속(회사명) */
    private String organization;
    /** 담당자 연락처 */
    private String contact;
    /** 사업자등록번호 (지금 화면에서는 비활성) */
    private String bizNo;
    /** 소개 (화면의 문의 내용) */
    private String introduction;
    private String managerName;
    /** 답변을 받을 이메일 (회원 이메일과 별개) */
    private String contactEmail;
    private String plannedEventName;
    private Integer expectedDailyVisitors;
    private LocalDateTime privacyAgreedAt;
    private String status;
    private String rejectReason;
    private Long reviewedBy;
    private LocalDateTime reviewedAt;
    private LocalDateTime createdAt;

    public Long getRequestId() { return requestId; }
    public void setRequestId(Long requestId) { this.requestId = requestId; }
    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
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
    public LocalDateTime getPrivacyAgreedAt() { return privacyAgreedAt; }
    public void setPrivacyAgreedAt(LocalDateTime privacyAgreedAt) { this.privacyAgreedAt = privacyAgreedAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getRejectReason() { return rejectReason; }
    public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
    public Long getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(Long reviewedBy) { this.reviewedBy = reviewedBy; }
    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
