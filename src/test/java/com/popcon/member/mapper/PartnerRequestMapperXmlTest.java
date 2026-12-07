package com.popcon.member.mapper;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [A-03][M-05] 관계자 신청 SQL (DB 없이 XML만 펼쳐 본다) */
class PartnerRequestMapperXmlTest {

    private static final String NS = "com.popcon.member.mapper.PartnerRequestMapper.";

    @Test
    void 승인은_신청_회원이_ACTIVE일_때만_바꾼다() throws Exception {
        String sql = MapperXml.load("mapper/member/PartnerRequestMapper.xml")
                .sql(NS + "updateApproved", Map.of("requestId", 1L, "adminId", 2L, "now", LocalDateTime.now()));

        assertThat(sql).contains("status = 'PENDING'")
                .contains("m.member_id = partner_request.member_id")
                .contains("m.status = 'ACTIVE'");
    }

    @Test
    void 탈퇴_회원의_심사_중_신청만_반려로_닫는다() throws Exception {
        String sql = MapperXml.load("mapper/member/PartnerRequestMapper.xml")
                .sql(NS + "rejectPendingByMember", Map.of("memberId", 1L, "reason", "탈퇴", "now", LocalDateTime.now()));

        assertThat(sql).contains("SET status = 'REJECTED'")
                .contains("WHERE member_id = ?")
                .contains("AND status = 'PENDING'");
    }
    @Test
    void 관계자가_유형을_더_승인받아도_이미_가진_유형은_그대로_두고_권한은_일반_회원만_바꾼다() throws Exception {
        String types = MapperXml.load("mapper/member/PartnerRequestMapper.xml")
                .sql(NS + "insertApprovedTypes", Map.of("requestId", 1L, "now", LocalDateTime.now()));
        String role = MapperXml.load("mapper/member/MemberMapper.xml")
                .sql("com.popcon.member.mapper.MemberMapper.updateRoleToPartner", Map.of("memberId", 1L));

        assertThat(types).contains("ON DUPLICATE KEY UPDATE");
        assertThat(role).contains("SET role = 'ROLE_PARTNER'").contains("AND role = 'ROLE_USER'");
    }

    @Test
    void 신청_유형은_신청_하나만_읽는다() throws Exception {
        String sql = MapperXml.load("mapper/member/PartnerRequestMapper.xml")
                .sql(NS + "findTypesByRequestId", Map.of("requestId", 1L));

        assertThat(sql).contains("FROM partner_request_type").contains("WHERE request_id = ?");
    }
}
