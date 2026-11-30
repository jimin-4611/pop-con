package com.popcon.review.mapper;

import com.popcon.review.domain.Report;
import com.popcon.review.dto.AdminReportRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [C] 신고 (report). 회원·대상당 1건 (uk_report_once) */
@Mapper
public interface ReportMapper {

    /** 이미 신고했으면 DuplicateKeyException */
    int insert(@Param("reporterMemberId") long reporterMemberId, @Param("targetType") String targetType,
               @Param("targetId") long targetId, @Param("reasonCode") String reasonCode,
               @Param("detail") String detail);

    Report findById(@Param("reportId") long reportId);

    List<AdminReportRow> findAdminPage(@Param("status") String status, @Param("offset") int offset,
                                       @Param("size") int size);

    long countByStatus(@Param("status") String status);

    /** 신고 한 건 처리. 처리 대기(PENDING)일 때만 */
    int markHandled(@Param("reportId") long reportId, @Param("status") String status,
                    @Param("adminId") long adminId, @Param("handledAt") LocalDateTime handledAt);

    /** 같은 대상의 처리 대기 신고를 한꺼번에 처리 (대상을 숨겼을 때) */
    int markTargetHandled(@Param("targetType") String targetType, @Param("targetId") long targetId,
                          @Param("status") String status, @Param("adminId") long adminId,
                          @Param("handledAt") LocalDateTime handledAt);

    /** 신고로 행사 숨김 (공개 중인 행사만). reject_reason에 사유를 남긴다 */
    int hideEvent(@Param("eventId") long eventId, @Param("reason") String reason);

    int hideRounds(@Param("eventId") long eventId, @Param("reason") String reason);

    /** 행사 등록 관계자 (알림용). 수집 행사는 null */
    Long findEventOwner(@Param("eventId") long eventId);
}
