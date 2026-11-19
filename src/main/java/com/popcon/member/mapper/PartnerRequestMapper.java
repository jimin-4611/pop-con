package com.popcon.member.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.dto.PartnerRequestRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [A-03] partner_request : 관계자 전환 신청 */
@Mapper
public interface PartnerRequestMapper {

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
