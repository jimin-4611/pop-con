package com.popcon.member.mapper;

import com.popcon.member.domain.PartnerRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PartnerRequestMapper {

    /** 신청 저장. 대기 중(PENDING) 신청이 이미 있으면 uk_partner_request_pending 위반 */
    int insert(PartnerRequest request);

    /** 신청 유형 저장 (ORGANIZER / STAY / SELLER) */
    int insertType(@Param("requestId") Long requestId, @Param("partnerType") String partnerType);

    /** 회원의 가장 최근 신청. 없으면 null */
    PartnerRequest findLatestByMemberId(Long memberId);
}
