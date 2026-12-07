package com.popcon.notification.service;

import com.popcon.member.domain.Member;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.member.service.PartnerRequestService;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.mapper.NotificationLookupMapper;
import com.popcon.notification.mapper.NotificationLookupMapper.EventBrief;
import com.popcon.ticketing.mapper.TicketingReviewMapper;
import com.popcon.ticketing.service.TicketingReviewService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** [N-03] 다른 파트의 일이 끝났을 때 남기는 알림 (문구·링크·받는 사람) */
class ActivityNotifierTest {

    private NotificationService notifications;
    private NotificationLookupMapper lookup;
    private ActivityNotifier notifier;

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationService.class);
        lookup = mock(NotificationLookupMapper.class);
        notifier = new ActivityNotifier(notifications, lookup);
        when(lookup.findEventBrief(10L)).thenReturn(new EventBrief(10L, "레미제라블", 77L, null));
        when(lookup.findEventBriefByTicket(500L)).thenReturn(new EventBrief(10L, "레미제라블", 77L, null));
    }

    @Test
    void 예매_확정은_내_티켓으로_보낸다() {
        notifier.bookingConfirmed(1L, 10L, 2);

        verify(notifications).notifyAfterCommit(eq(1L), eq(NotificationType.BOOKING_CONFIRMED), eq("예매가 확정됐어요"),
                contains("「레미제라블」 2매"), eq(ActivityNotifier.LINK_MY_TICKETS));
    }

    @Test
    void 회차로_나눠_파는_행사는_예매_양도_알림에_회차를_적고_심사_알림에는_적지_않는다() {
        when(lookup.findEventBrief(20L)).thenReturn(new EventBrief(20L, "레미제라블", 77L, 2));
        when(lookup.findEventBriefByTicket(600L)).thenReturn(new EventBrief(20L, "레미제라블", 77L, 2));

        notifier.bookingConfirmed(1L, 20L, 2);
        notifier.transferRequested(2L, 600L);
        notifier.ticketingApproved(20L);

        verify(notifications).notifyAfterCommit(eq(1L), eq(NotificationType.BOOKING_CONFIRMED), anyString(),
                contains("「레미제라블」 2회차 2매"), anyString());
        verify(notifications).notifyAfterCommit(eq(2L), eq(NotificationType.TICKET_TRANSFER), anyString(),
                contains("「레미제라블」 2회차 티켓"), anyString());
        verify(notifications).notifyAfterCommit(eq(77L), eq(NotificationType.EVENT_REVIEW), anyString(),
                eq("「레미제라블」 티켓팅이 공개됐어요."), anyString());
    }

    @Test
    void 양도_요청은_받는_사람에게_성사는_둘_다에게() {
        notifier.transferRequested(2L, 500L);
        notifier.transferCompleted(1L, 2L, 10L);

        verify(notifications).notifyAfterCommit(eq(2L), eq(NotificationType.TICKET_TRANSFER),
                eq("티켓 양도 요청이 도착했어요"), contains("레미제라블"), anyString());
        verify(notifications).notifyAfterCommit(eq(1L), eq(NotificationType.TICKET_TRANSFER),
                eq("티켓 양도가 완료됐어요"), anyString(), anyString());
        verify(notifications).notifyAfterCommit(eq(2L), eq(NotificationType.TICKET_TRANSFER),
                eq("양도받은 티켓이 발급됐어요"), anyString(), anyString());
    }

    @Test
    void 티켓팅_심사_결과는_행사를_올린_관계자에게() {
        notifier.ticketingRejected(10L, "포스터 저작권 확인 필요");

        verify(notifications).notifyAfterCommit(eq(77L), eq(NotificationType.EVENT_REVIEW), eq("티켓팅 등록이 반려됐어요"),
                contains("포스터 저작권 확인 필요"), eq(ActivityNotifier.LINK_PARTNER));
    }

    @Test
    void 주최_회원이_없는_행사는_심사_알림을_남기지_않는다() {
        when(lookup.findEventBrief(11L)).thenReturn(new EventBrief(11L, "수집 행사", null, null));

        notifier.ticketingApproved(11L);
        notifier.ticketingApproved(12L); // 없는 행사

        verifyNoInteractions(notifications);
    }

    @Test
    void 행사_이름을_못_찾으면_행사로_적는다() {
        notifier.bookingConfirmed(1L, 999L, 1);

        verify(notifications).notifyAfterCommit(eq(1L), anyString(), anyString(), contains("행사 1매"), anyString());
    }

    // ===== 다른 파트 서비스에 건 훅 =====

    @Test
    void 관계자_승인_반려_뒤에_신청자에게_알림() {
        MemberMapper memberMapper = mock(MemberMapper.class);
        PartnerRequestMapper requestMapper = mock(PartnerRequestMapper.class);
        ActivityNotifier hook = mock(ActivityNotifier.class);
        Member admin = new Member();
        admin.setRole("ROLE_ADMIN");
        admin.setStatus("ACTIVE");
        when(memberMapper.findById(1L)).thenReturn(admin);
        PartnerRequestRow row = new PartnerRequestRow();
        row.setRequestId(5L);
        row.setMemberId(9L);
        row.setStatus("PENDING");
        when(requestMapper.findById(5L)).thenReturn(row);
        when(requestMapper.countRequestedTypes(5L)).thenReturn(1);
        when(requestMapper.updateApproved(eq(5L), eq(1L), any())).thenReturn(1);
        when(requestMapper.updateRejected(eq(5L), eq(1L), eq("서류 부족"), any())).thenReturn(1);
        PartnerRequestService service = new PartnerRequestService(requestMapper, memberMapper,
                new AdminGuard(memberMapper), hook, mock(com.popcon.member.security.SessionEpochService.class));

        service.approve(5L, 1L);
        service.reject(5L, "  서류 부족 ", 1L);

        verify(hook).partnerApproved(9L);
        verify(hook).partnerRejected(9L, "서류 부족");
    }

    @Test
    void 티켓팅_심사가_이미_처리됐으면_알림도_없다() {
        MemberMapper memberMapper = mock(MemberMapper.class);
        TicketingReviewMapper reviewMapper = mock(TicketingReviewMapper.class);
        ActivityNotifier hook = mock(ActivityNotifier.class);
        Member admin = new Member();
        admin.setRole("ROLE_ADMIN");
        admin.setStatus("ACTIVE");
        when(memberMapper.findById(1L)).thenReturn(admin);
        when(reviewMapper.approve(eq(10L), any())).thenReturn(0);
        when(reviewMapper.approve(eq(11L), any())).thenReturn(1);
        when(reviewMapper.lockPendingLayoutVersion(10L)).thenReturn(0);
        when(reviewMapper.lockPendingLayoutVersion(11L)).thenReturn(0);
        TicketingReviewService service = new TicketingReviewService(new AdminGuard(memberMapper), reviewMapper, hook);

        assertThatThrownBy(() -> service.approve(1L, 10L, 0)).isInstanceOf(AdminActionException.class);
        service.approve(1L, 11L, 0);

        verify(hook, never()).ticketingApproved(10L);
        verify(hook).ticketingApproved(11L);
        verify(hook, never()).ticketingRejected(anyLong(), anyString());
    }
}
