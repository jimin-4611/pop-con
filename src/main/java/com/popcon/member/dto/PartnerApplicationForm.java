package com.popcon.member.dto;

import java.util.List;

/**
 * [M-08] 내 정보에서 하는 관계자 신청 (가입한 뒤 신청, 반려 뒤 재신청, 관계자의 유형 추가).
 * 입력 칸은 가입 때 행사 주최사 신청과 같다 (partner_request에 유형별 칸이 따로 없다).
 * types: ORGANIZER / STAY / SELLER 중 하나 이상 (partner_request_type)
 */
public class PartnerApplicationForm extends SignupForm.OrganizerApplication {

    private List<String> types;

    public List<String> getTypes() { return types; }
    public void setTypes(List<String> types) { this.types = types; }
}
