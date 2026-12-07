package com.popcon.member.service;

import com.popcon.member.domain.Member;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSuspensionMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.security.SessionEpochService;
import com.popcon.notification.service.ActivityNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [A-02][A-03] 관리자 서비스 단위 테스트 */
class AdminServiceTest {

    private static final long ADMIN_ID = 1L;
    private static final long MEMBER_ID = 2L;
    private static final long REQUEST_ID = 10L;

    private MemberMapper memberMapper;
    private MemberSuspensionMapper suspensionMapper;
    private PartnerRequestMapper requestMapper;
    private SessionEpochService sessionEpochs;
    private MemberSuspensionService suspensionService;
    private PartnerRequestService partnerRequestService;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        suspensionMapper = mock(MemberSuspensionMapper.class);
        requestMapper = mock(PartnerRequestMapper.class);
        AdminGuard guard = new AdminGuard(memberMapper);
        sessionEpochs = mock(SessionEpochService.class);
        suspensionService = new MemberSuspensionService(memberMapper, suspensionMapper, guard, sessionEpochs);
        partnerRequestService = new PartnerRequestService(requestMapper, memberMapper, guard,
                mock(ActivityNotifier.class), sessionEpochs);
        when(memberMapper.findById(ADMIN_ID)).thenReturn(member("ROLE_ADMIN", "ACTIVE"));
    }

    @Test
    void 정지하면_사유와_함께_이력이_남는다() {
        when(memberMapper.updateSuspended(MEMBER_ID)).thenReturn(1);

        suspensionService.suspend(MEMBER_ID, "  매크로 사용  ", ADMIN_ID);

        verify(suspensionMapper).insert(MEMBER_ID, "SUSPEND", "매크로 사용", ADMIN_ID);
        // 정지 전에 로그인해 둔 세션을 끊는다
        verify(sessionEpochs).revokeAfterCommit(MEMBER_ID);
    }

    @Test
    void 사유가_비면_정지하지_않는다() {
        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.suspend(MEMBER_ID, "   ", ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(memberMapper, never()).updateSuspended(anyLong());
    }

    @Test
    void 관리자_계정은_정지할_수_없고_이력도_남지_않는다() {
        when(memberMapper.updateSuspended(MEMBER_ID)).thenReturn(0);
        when(memberMapper.findById(MEMBER_ID)).thenReturn(member("ROLE_ADMIN", "ACTIVE"));

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.suspend(MEMBER_ID, "사유", ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(suspensionMapper, never()).insert(anyLong(), any(), any(), anyLong());
    }

    @Test
    void 정지_상태가_아니면_해제할_수_없다() {
        when(memberMapper.updateReleased(MEMBER_ID)).thenReturn(0);
        when(memberMapper.findById(MEMBER_ID)).thenReturn(member("ROLE_USER", "ACTIVE"));

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.release(MEMBER_ID, "사유", ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        verify(suspensionMapper, never()).insert(anyLong(), any(), any(), anyLong());
    }

    @Test
    void 권한이_내려간_관리자의_세션으로는_조치할_수_없다() {
        when(memberMapper.findById(ADMIN_ID)).thenReturn(member("ROLE_USER", "ACTIVE"));

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.suspend(MEMBER_ID, "사유", ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(memberMapper, never()).updateSuspended(anyLong());
    }

    @Test
    void 승인하면_유형이_들어가고_권한이_관계자로_바뀐다() {
        when(requestMapper.findById(REQUEST_ID)).thenReturn(request("PENDING"));
        when(requestMapper.countRequestedTypes(REQUEST_ID)).thenReturn(2);
        when(requestMapper.updateApproved(eq(REQUEST_ID), eq(ADMIN_ID), any())).thenReturn(1);

        partnerRequestService.approve(REQUEST_ID, ADMIN_ID);

        verify(requestMapper).insertApprovedTypes(eq(REQUEST_ID), any());
        verify(memberMapper).updateRoleToPartner(MEMBER_ID);
        verify(sessionEpochs).revokeAfterCommit(MEMBER_ID);
    }

    @Test
    void 다른_관리자가_먼저_처리한_신청은_승인되지_않는다() {
        when(requestMapper.findById(REQUEST_ID)).thenReturn(request("PENDING"));
        when(requestMapper.countRequestedTypes(REQUEST_ID)).thenReturn(1);
        when(requestMapper.updateApproved(eq(REQUEST_ID), eq(ADMIN_ID), any())).thenReturn(0);

        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> partnerRequestService.approve(REQUEST_ID, ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessage()).contains("이미 처리된");
        verify(requestMapper, never()).insertApprovedTypes(anyLong(), any());
        verify(memberMapper, never()).updateRoleToPartner(anyLong());
    }

    @Test
    void 정지되거나_탈퇴한_회원의_신청은_승인하지_않는다() {
        for (String memberStatus : new String[]{"SUSPENDED", "WITHDRAWN"}) {
            PartnerRequestRow row = request("PENDING");
            row.setMemberStatus(memberStatus);
            when(requestMapper.findById(REQUEST_ID)).thenReturn(row);
            when(requestMapper.countRequestedTypes(REQUEST_ID)).thenReturn(1);
            // updateApproved는 회원이 ACTIVE일 때만 바꾼다 (PartnerRequestMapper.xml)
            when(requestMapper.updateApproved(eq(REQUEST_ID), eq(ADMIN_ID), any())).thenReturn(0);

            AdminActionException e = catchThrowableOfType(AdminActionException.class,
                    () -> partnerRequestService.approve(REQUEST_ID, ADMIN_ID));

            assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(e.getMessage()).contains("승인할 수 없습니다");
        }
        verify(requestMapper, never()).insertApprovedTypes(anyLong(), any());
        verify(memberMapper, never()).updateRoleToPartner(anyLong());
        verify(sessionEpochs, never()).revokeAfterCommit(MEMBER_ID);
    }

    @Test
    void 반려는_사유가_필수다() {
        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> partnerRequestService.reject(REQUEST_ID, null, ADMIN_ID));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(requestMapper, never()).updateRejected(anyLong(), anyLong(), any(), any());
    }

    private static Member member(String role, String status) {
        Member m = new Member();
        m.setRole(role);
        m.setStatus(status);
        return m;
    }

    private static PartnerRequestRow request(String status) {
        PartnerRequestRow r = new PartnerRequestRow();
        r.setRequestId(REQUEST_ID);
        r.setMemberId(MEMBER_ID);
        r.setStatus(status);
        r.setMemberStatus("ACTIVE");
        return r;
    }
}
