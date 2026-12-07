package com.popcon.ticketing.service;

import com.popcon.member.domain.Member;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.mapper.TicketingReviewMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P] 관리자 지정석 심사: 승인은 관리자가 본 version에만 (BBE-3, AGENTS.md 4장 ③) */
class TicketingReviewServiceTest {
    private static final long ADMIN = 1L;
    private static final long EVENT = 20L;

    private TicketingReviewMapper mapper;
    private ActivityNotifier notifier;
    private TicketingReviewService service;

    @BeforeEach
    void setUp() {
        MemberMapper members = mock(MemberMapper.class);
        Member admin = new Member();
        admin.setRole("ROLE_ADMIN");
        admin.setStatus("ACTIVE");
        when(members.findById(ADMIN)).thenReturn(admin);
        mapper = mock(TicketingReviewMapper.class);
        notifier = mock(ActivityNotifier.class);
        service = new TicketingReviewService(new AdminGuard(members), mapper, notifier);
    }

    @Test
    void 관리자가_본_뒤_관계자가_고쳤으면_승인하지_않는다() {
        when(mapper.lockPendingLayoutVersion(EVENT)).thenReturn(4);

        assertThatThrownBy(() -> service.approve(ADMIN, EVENT, 3))
                .isInstanceOfSatisfying(AdminActionException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(409);
                    assertThat(e.getMessage()).isEqualTo(TicketingReviewService.CONTENT_CHANGED);
                });
        verify(mapper, never()).approve(anyLong(), any());
        verify(mapper, never()).approveRounds(anyLong(), any());
        verify(notifier, never()).ticketingApproved(anyLong());
    }

    @Test
    void 본_version과_같으면_배치도를_먼저_잠그고_승인한다() {
        when(mapper.lockPendingLayoutVersion(EVENT)).thenReturn(3);
        when(mapper.approve(eq(EVENT), any())).thenReturn(1);

        service.approve(ADMIN, EVENT, 3);

        InOrder order = inOrder(mapper, notifier);
        order.verify(mapper).lockPendingLayoutVersion(EVENT);
        order.verify(mapper).approve(eq(EVENT), any());
        order.verify(mapper).approveRounds(eq(EVENT), any());
        order.verify(notifier).ticketingApproved(EVENT);
    }

    @Test
    void 심사_대기가_아니면_이미_처리된_것으로_409() {
        when(mapper.lockPendingLayoutVersion(EVENT)).thenReturn(null);

        assertThatThrownBy(() -> service.approve(ADMIN, EVENT, 0))
                .isInstanceOfSatisfying(AdminActionException.class,
                        e -> assertThat(e.getMessage()).contains("이미 처리됐거나"));
        verify(mapper, never()).approve(anyLong(), any());
    }
}
