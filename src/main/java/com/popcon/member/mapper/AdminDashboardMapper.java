package com.popcon.member.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.dto.AdminActivityRow;
import com.popcon.member.dto.AdminMemberSummary;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 관리자 대시보드: 회원 집계와 처리 이력 (읽기 전용) */
@Mapper
public interface AdminDashboardMapper {

    /** @param recentSince 이 시각 이후 가입한 회원을 joinedRecently로 센다 */
    AdminMemberSummary findMemberSummary(@Param("recentSince") LocalDateTime recentSince);

    /** 정지·해제와 관계자 승인·반려를 합쳐 최신순으로 */
    List<AdminActivityRow> findActivity(@Param("page") PageRequest page);

    long countActivity();
}
