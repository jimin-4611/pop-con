package com.popcon.member.dto;

import java.time.LocalDateTime;

/** 회원이 승인받은 관계자 유형 한 줄 (member_partner_type). partnerType: ORGANIZER / STAY / SELLER */
public class PartnerTypeRow {

    private String partnerType;
    private LocalDateTime approvedAt;

    public String getPartnerType() { return partnerType; }
    public void setPartnerType(String partnerType) { this.partnerType = partnerType; }
    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }
}
