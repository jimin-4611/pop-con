package com.popcon.member.mapper;

import com.popcon.member.dto.SuspensionHistoryRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** [A-02] member_suspension : 계정 정지·해제 이력 */
@Mapper
public interface MemberSuspensionMapper {

    /** action: SUSPEND / RELEASE */
    int insert(@Param("memberId") Long memberId,
               @Param("action") String action,
               @Param("reason") String reason,
               @Param("adminId") Long adminId);

    /** 최신순 */
    List<SuspensionHistoryRow> findByMemberId(Long memberId);
}
