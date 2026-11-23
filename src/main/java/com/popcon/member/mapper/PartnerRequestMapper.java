package com.popcon.member.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.dto.PartnerTypeRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** partner_request : 관계자 전환 신청 ([M-08] 신청, [A-03] 승인·반려) */
@Mapper
public interface PartnerRequestMapper {

    // ===== [M-08] 신청 (회원가입 때 행사 주최사로 가입하면 같이 저장) =====

    /** 신청 저장. 대기 중(PENDING) 신청이 이미 있으면 uk_partner_request_pending 위반 */
    int insert(PartnerRequest request);

    /** 신청 유형 저장 (ORGANIZER / STAY / SELLER) */
    int insertType(@Param("requestId") Long requestId, @Param("partnerType") String partnerType);

    /** 회원의 가장 최근 신청. 없으면 null */
    PartnerRequest findLatestByMemberId(Long memberId);

    /** [M-08] 회원의 가장 최근 승인된 신청 (관계자 정보 표시용). 없으면 null */
    PartnerRequest findLatestApprovedByMemberId(Long memberId);

    /** [M-08] 회원이 승인받은 관계자 유형 (member_partner_type) */
    List<PartnerTypeRow> findApprovedTypes(Long memberId);

    // ===== [A-03] 관리자 승인·반려 =====

    PartnerRequestRow findById(Long requestId);

    /** status가 null이면 전체. 오래된 신청부터 */
    List<PartnerRequestRow> findPage(@Param("status") String status, @Param("page") PageRequest page);

    long countPage(@Param("status") String status);

    /** PENDING일 때만 승인. 0행이면 이미 처리됐거나 없는 신청 */
    int updateApproved(@Param("requestId") Long requestId,
                       @Param("adminId") Long adminId,
                       @Param("now") LocalDateTime now);

    /** PENDING일 때만 반려. 0행이면 이미 처리됐거나 없는 신청 */
    int updateRejected(@Param("requestId") Long requestId,
                       @Param("adminId") Long adminId,
                       @Param("reason") String reason,
                       @Param("now") LocalDateTime now);

    /** 신청한 유형을 member_partner_type에 넣는다. 회원이 이미 가진 유형은 그대로 둔다 */
    int insertApprovedTypes(@Param("requestId") Long requestId, @Param("now") LocalDateTime now);

    int countRequestedTypes(Long requestId);
}
