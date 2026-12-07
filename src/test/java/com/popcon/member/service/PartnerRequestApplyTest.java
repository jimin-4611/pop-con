package com.popcon.member.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.MyInfoDtos.MyPartnerStatus;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.dto.PartnerTypeRow;
import com.popcon.member.dto.SignupForm.OrganizerApplication;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSuspensionMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.security.SessionEpochService;
import com.popcon.notification.service.ActivityNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [M-08] 내 정보에서 관계자 신청 (BBE-4), [A-02][A-03] 관리자 목록 필터 검증 (BBE-12) */
class PartnerRequestApplyTest {

    private static final long MEMBER_ID = 2L;
    private static final long ADMIN_ID = 1L;
    private static final long NEW_REQUEST_ID = 30L;

    private MemberMapper memberMapper;
    private PartnerRequestMapper requestMapper;
    private SessionEpochService sessionEpochs;
    private PartnerRequestService service;
    private MemberSuspensionService suspensionService;
    private Member member;

    @BeforeEach
    void setUp() {
        memberMapper = mock(MemberMapper.class);
        requestMapper = mock(PartnerRequestMapper.class);
        sessionEpochs = mock(SessionEpochService.class);
        AdminGuard guard = new AdminGuard(memberMapper);
        service = new PartnerRequestService(requestMapper, memberMapper, guard, mock(ActivityNotifier.class),
                sessionEpochs);
        suspensionService = new MemberSuspensionService(memberMapper, mock(MemberSuspensionMapper.class), guard,
                sessionEpochs);

        member = member("ROLE_USER", "ACTIVE");
        when(memberMapper.findById(MEMBER_ID)).thenReturn(member);
        Member admin = member("ROLE_ADMIN", "ACTIVE");
        when(memberMapper.findById(ADMIN_ID)).thenReturn(admin);
        when(requestMapper.findApprovedTypes(MEMBER_ID)).thenReturn(List.of());
        // insert가 PK를 채워 준다 (useGeneratedKeys)
        doAnswer(inv -> {
            inv.<PartnerRequest>getArgument(0).setRequestId(NEW_REQUEST_ID);
            return 1;
        }).when(requestMapper).insert(any(PartnerRequest.class));
    }

    // ===== 신청 =====

    @Test
    void 일반_회원은_여러_유형을_한_번에_신청한다_중복은_하나로() {
        MyPartnerStatus status = service.apply(MEMBER_ID, List.of("SELLER", "ORGANIZER", "SELLER"), application());

        InOrder order = inOrder(requestMapper);
        order.verify(requestMapper).insert(any(PartnerRequest.class));
        order.verify(requestMapper).insertType(NEW_REQUEST_ID, "ORGANIZER");
        order.verify(requestMapper).insertType(NEW_REQUEST_ID, "SELLER");
        verify(requestMapper, never()).insertType(NEW_REQUEST_ID, "STAY");
        // 신청만으로는 권한이 바뀌지 않는다 (승인은 관리자 A-03)
        verify(memberMapper, never()).updateRoleToPartner(anyLong());
        assertThat(status).isNotNull();
    }

    @Test
    void 신청_내용은_가입_때_주최사_신청과_같이_다듬어_저장한다() {
        OrganizerApplication app = application();
        app.setOrganization("  팝콘컴퍼니 ");
        app.setContactEmail(" Owner@Example.COM ");
        app.setPlannedEventName("  ");

        service.apply(MEMBER_ID, List.of("STAY"), app);

        verify(requestMapper).insert(org.mockito.ArgumentMatchers.argThat(r ->
                r.getMemberId() == MEMBER_ID
                        && "팝콘컴퍼니".equals(r.getOrganization())
                        && "owner@example.com".equals(r.getContactEmail())
                        && r.getPlannedEventName() == null
                        && r.getPrivacyAgreedAt() != null));
    }

    @Test
    void 반려된_회원은_다시_신청할_수_있다() {
        when(requestMapper.findLatestByMemberId(MEMBER_ID)).thenReturn(latest(PartnerRequest.REJECTED, "서류 부족"));

        service.apply(MEMBER_ID, List.of("ORGANIZER"), application());

        verify(requestMapper).insertType(NEW_REQUEST_ID, "ORGANIZER");
    }

    @Test
    void 심사_중인_신청이_있으면_409이고_새로_만들지_않는다() {
        when(requestMapper.findLatestByMemberId(MEMBER_ID)).thenReturn(latest(PartnerRequest.PENDING, null));

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessage()).isEqualTo(PartnerRequestService.PENDING_MESSAGE);
        verify(requestMapper, never()).insert(any());
    }

    @Test
    void 동시에_들어온_신청은_DB_유니크_키로_하나만_남고_나머지는_409() {
        doThrow(new DuplicateKeyException("uk_partner_request_pending")).when(requestMapper).insert(any());

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getMessage()).isEqualTo(PartnerRequestService.PENDING_MESSAGE);
        verify(requestMapper, never()).insertType(anyLong(), anyString());
    }

    @Test
    void 이미_가진_유형은_다시_신청하지_않는다() {
        member.setRole("ROLE_PARTNER");
        when(requestMapper.findApprovedTypes(MEMBER_ID)).thenReturn(List.of(type("ORGANIZER")));

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("ORGANIZER", "STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(e.getField()).isEqualTo("types");
        assertThat(e.getMessage()).contains("행사 주최").doesNotContain("숙소");
        verify(requestMapper, never()).insert(any());
    }

    @Test
    void 관계자는_없는_유형을_더_신청할_수_있다() {
        member.setRole("ROLE_PARTNER");
        when(requestMapper.findApprovedTypes(MEMBER_ID)).thenReturn(List.of(type("ORGANIZER")));
        when(requestMapper.findLatestByMemberId(MEMBER_ID)).thenReturn(latest(PartnerRequest.APPROVED, null));

        service.apply(MEMBER_ID, List.of("STAY"), application());

        verify(requestMapper).insertType(NEW_REQUEST_ID, "STAY");
        verify(requestMapper, never()).insertType(NEW_REQUEST_ID, "ORGANIZER");
    }

    @Test
    void 정지_회원은_신청할_수_없다_403() {
        member.setStatus("SUSPENDED");

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(e.getMessage()).isEqualTo(PartnerRequestService.SUSPENDED_MESSAGE);
        verify(requestMapper, never()).insert(any());
    }

    @Test
    void 관리자_계정은_신청하지_않는다() {
        member.setRole("ROLE_ADMIN");

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        verify(requestMapper, never()).insert(any());
    }

    @Test
    void 유형이_없거나_모르는_값이면_400() {
        List<List<String>> bad = new ArrayList<>();
        bad.add(null);
        bad.add(List.of());
        bad.add(List.of("ADMIN"));
        bad.add(List.of("stay"));
        bad.add(Arrays.asList("STAY", null));
        for (List<String> types : bad) {
            MyAccountException e = catchThrowableOfType(MyAccountException.class,
                    () -> service.apply(MEMBER_ID, types, application()));

            assertThat(e.getStatus()).as(String.valueOf(types)).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(e.getField()).isEqualTo("types");
        }
        verify(requestMapper, never()).insert(any());
    }

    @Test
    void 탈퇴했거나_없는_회원은_401() {
        member.setStatus("WITHDRAWN");

        MyAccountException e = catchThrowableOfType(MyAccountException.class,
                () -> service.apply(MEMBER_ID, List.of("STAY"), application()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    // ===== 현황 =====

    @Test
    void 현황_심사_중이면_신청할_수_없고_신청한_유형을_보여_준다() {
        when(requestMapper.findLatestByMemberId(MEMBER_ID)).thenReturn(latest(PartnerRequest.PENDING, null));
        when(requestMapper.findTypesByRequestId(20L)).thenReturn(List.of("SELLER", "STAY"));

        MyPartnerStatus status = service.myStatus(MEMBER_ID);

        assertThat(status.canApply()).isFalse();
        assertThat(status.applyBlockedReason()).isEqualTo(PartnerRequestService.PENDING_MESSAGE);
        assertThat(status.latest().status()).isEqualTo("PENDING");
        assertThat(status.latest().types()).containsExactly("SELLER", "STAY");
        assertThat(status.requestableTypes()).containsExactly("ORGANIZER", "STAY", "SELLER");
    }

    @Test
    void 현황_반려되면_사유를_보여_주고_다시_신청할_수_있다() {
        when(requestMapper.findLatestByMemberId(MEMBER_ID)).thenReturn(latest(PartnerRequest.REJECTED, "서류 부족"));

        MyPartnerStatus status = service.myStatus(MEMBER_ID);

        assertThat(status.canApply()).isTrue();
        assertThat(status.applyBlockedReason()).isNull();
        assertThat(status.latest().rejectReason()).isEqualTo("서류 부족");
        assertThat(status.latest().organization()).isEqualTo("팝콘컴퍼니");
    }

    @Test
    void 현황_승인받은_유형은_빼고_남은_유형만_신청할_수_있다() {
        member.setRole("ROLE_PARTNER");
        when(requestMapper.findApprovedTypes(MEMBER_ID)).thenReturn(List.of(type("ORGANIZER")));

        MyPartnerStatus status = service.myStatus(MEMBER_ID);

        assertThat(status.approvedTypes()).extracting(PartnerTypeRow::getPartnerType).containsExactly("ORGANIZER");
        assertThat(status.requestableTypes()).containsExactly("STAY", "SELLER");
        assertThat(status.canApply()).isTrue();
        assertThat(status.latest()).isNull();
    }

    @Test
    void 현황_모든_유형을_가졌거나_정지된_회원은_신청할_수_없다() {
        member.setRole("ROLE_PARTNER");
        when(requestMapper.findApprovedTypes(MEMBER_ID))
                .thenReturn(List.of(type("ORGANIZER"), type("SELLER"), type("STAY")));
        MyPartnerStatus all = service.myStatus(MEMBER_ID);
        assertThat(all.canApply()).isFalse();
        assertThat(all.applyBlockedReason()).isEqualTo(PartnerRequestService.ALL_TYPES_MESSAGE);
        assertThat(all.requestableTypes()).isEmpty();

        member.setStatus("SUSPENDED");
        MyPartnerStatus suspended = service.myStatus(MEMBER_ID);
        assertThat(suspended.canApply()).isFalse();
        assertThat(suspended.applyBlockedReason()).isEqualTo(PartnerRequestService.SUSPENDED_MESSAGE);
    }

    // ===== 승인 (관리자 흐름은 그대로) =====

    @Test
    void 관계자가_더_신청한_유형을_승인하면_유형만_더해지고_권한_변경은_ROLE_USER일_때만_SQL이_한다() {
        PartnerRequestRow row = new PartnerRequestRow();
        row.setRequestId(NEW_REQUEST_ID);
        row.setMemberId(MEMBER_ID);
        row.setStatus("PENDING");
        row.setMemberStatus("ACTIVE");
        when(requestMapper.findById(NEW_REQUEST_ID)).thenReturn(row);
        when(requestMapper.countRequestedTypes(NEW_REQUEST_ID)).thenReturn(1);
        when(requestMapper.updateApproved(eq(NEW_REQUEST_ID), eq(ADMIN_ID), any())).thenReturn(1);

        service.approve(NEW_REQUEST_ID, ADMIN_ID);

        verify(requestMapper).insertApprovedTypes(eq(NEW_REQUEST_ID), any());
        // updateRoleToPartner는 role = 'ROLE_USER'일 때만 바꾼다. 이미 관계자면 0행으로 그대로 (PartnerRequestMapperXmlTest)
        verify(memberMapper).updateRoleToPartner(MEMBER_ID);
        verify(sessionEpochs).revokeAfterCommit(MEMBER_ID);
    }

    // ===== BBE-12 관리자 목록 필터 =====

    @Test
    void 관계자_신청_목록은_모르는_상태값이면_400() {
        AdminActionException e = catchThrowableOfType(AdminActionException.class,
                () -> service.findRequests("bogus", new PageRequest()));

        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(e.getMessage()).isEqualTo(PartnerRequestService.INVALID_STATUS_MESSAGE);
        verify(requestMapper, never()).findPage(any(), any());
    }

    @Test
    void 관계자_신청_목록은_빈_상태값이면_전체() {
        service.findRequests(" ", new PageRequest());
        service.findRequests("REJECTED", new PageRequest());

        verify(requestMapper).findPage(isNull(), any());
        verify(requestMapper).findPage(eq("REJECTED"), any());
    }

    @Test
    void 회원_목록은_모르는_상태나_권한이면_400() {
        AdminActionException badStatus = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.findMembers("FOO", null, null, new PageRequest()));
        AdminActionException badRole = catchThrowableOfType(AdminActionException.class,
                () -> suspensionService.findMembers(null, "FOO", null, new PageRequest()));

        assertThat(badStatus.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badStatus.getMessage()).isEqualTo(MemberSuspensionService.INVALID_STATUS_MESSAGE);
        assertThat(badRole.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(badRole.getMessage()).isEqualTo(MemberSuspensionService.INVALID_ROLE_MESSAGE);
        verify(memberMapper, never()).findAdminPage(any(), any(), any(), any());
    }

    @Test
    void 회원_목록은_빈_값이면_전체_맞는_값이면_그대로_거른다() {
        suspensionService.findMembers("", " ", null, new PageRequest());
        suspensionService.findMembers("SUSPENDED", "ROLE_PARTNER", " 팝콘 ", new PageRequest());

        verify(memberMapper).findAdminPage(isNull(), isNull(), isNull(), any());
        verify(memberMapper).findAdminPage(eq("SUSPENDED"), eq("ROLE_PARTNER"), eq("팝콘"), any());
    }

    private static OrganizerApplication application() {
        OrganizerApplication app = new OrganizerApplication();
        app.setOrganization("팝콘컴퍼니");
        app.setManagerName("김담당");
        app.setContactEmail("owner@example.com");
        app.setContact("010-1234-5678");
        app.setIntroduction("숙소도 같이 운영해요");
        app.setPrivacyAgreed(true);
        return app;
    }

    private static PartnerRequest latest(String status, String rejectReason) {
        PartnerRequest r = new PartnerRequest();
        r.setRequestId(20L);
        r.setMemberId(MEMBER_ID);
        r.setStatus(status);
        r.setRejectReason(rejectReason);
        r.setOrganization("팝콘컴퍼니");
        r.setCreatedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        return r;
    }

    private static PartnerTypeRow type(String code) {
        PartnerTypeRow row = new PartnerTypeRow();
        row.setPartnerType(code);
        row.setApprovedAt(LocalDateTime.of(2026, 11, 1, 10, 0));
        return row;
    }

    private static Member member(String role, String status) {
        Member m = new Member();
        m.setMemberId(role.equals("ROLE_ADMIN") ? ADMIN_ID : MEMBER_ID);
        m.setRole(role);
        m.setStatus(status);
        return m;
    }
}
