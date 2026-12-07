package com.popcon.lottery.service;

import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.DrawSeat;
import com.popcon.lottery.mapper.LotteryMapper.EntryGrade;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [L-03] 추첨 실행 단위 테스트 */
class LotteryDrawServiceTest {
    private static final long LOTTERY = 3L;
    private static final long EVENT = 7L;
    private static final long LAYOUT = 9L;
    private final LocalDateTime now = LocalDateTime.of(2026, 12, 1, 12, 0);

    private LotteryMapper mapper;
    private WaitlistMapper saleMapper;
    private NotificationService notifications;
    private LotteryDrawService service;

    @BeforeEach
    void setUp() {
        mapper = mock(LotteryMapper.class);
        saleMapper = mock(WaitlistMapper.class);
        notifications = mock(NotificationService.class);
        service = new LotteryDrawService(mapper, saleMapper, notifications, new Random(1));
        when(saleMapper.findTicketingByEvent(EVENT)).thenReturn(new SaleTicketing(1L, EVENT, LAYOUT, "콘서트",
                "APPROVED", now.minusDays(3), now.plusDays(3), 4, 99L, now.plusDays(5), 2));
        when(mapper.holdSeatsForWinner(anyList(), anyLong(), any()))
                .thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());
    }

    private void lottery(String status, LocalDateTime drawAt) {
        when(mapper.lockLotterySkipLocked(LOTTERY)).thenReturn(new LotteryRow(LOTTERY, EVENT, now.minusDays(2),
                now.minusDays(1), drawAt, 2, status, null));
    }

    @Test
    void 당첨자는_좌석을_결제_기한까지_잡고_나머지는_낙첨_처리한다() {
        lottery("READY", now.minusMinutes(1));
        when(mapper.findAppliedEntries(LOTTERY)).thenReturn(List.of(
                new EntryRow(1, LOTTERY, 101, 1, "APPLIED", null, null, now),
                new EntryRow(2, LOTTERY, 102, 1, "APPLIED", null, null, now)));
        when(mapper.findEntryGrades(List.of(1L, 2L))).thenReturn(List.of(new EntryGrade(1, 50000, 1),
                new EntryGrade(2, 50000, 1)));
        when(mapper.lockAvailableSeats(LAYOUT)).thenReturn(List.of(new DrawSeat(11, 50000, 1, 1)));

        assertThat(service.draw(LOTTERY, now)).isTrue();

        LocalDateTime deadline = now.plusHours(24);
        verify(mapper).holdSeatsForWinner(eq(List.of(11L)), anyLong(), eq(deadline));
        verify(mapper).markWon(anyLong(), eq(deadline), eq(now));
        InOrder order = inOrder(mapper);
        order.verify(mapper).lockLotterySkipLocked(LOTTERY);
        order.verify(mapper).lockAvailableSeats(LAYOUT);
        order.verify(mapper).markLost(LOTTERY, now);
        order.verify(mapper).markDrawn(LOTTERY, now);
        // 당첨·낙첨 알림은 응모자 수만큼이라 한 묶음으로 저장한다 (회원마다 트랜잭션을 따로 열지 않는다)
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<NotificationService.Notice>> notices =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(notifications).notifyAllAfterCommit(notices.capture());
        verify(notifications, never()).notifyAfterCommit(anyLong(), any(), any(), any(), any());
        assertThat(notices.getValue()).extracting(NotificationService.Notice::memberId).containsExactlyInAnyOrder(101L, 102L);
        assertThat(notices.getValue()).extracting(NotificationService.Notice::title)
                .containsExactlyInAnyOrder("추첨에 당첨됐어요", "아쉽게도 당첨되지 않았어요");
        assertThat(notices.getValue()).allMatch(n -> NotificationType.LOTTERY_RESULT.equals(n.type()));
        assertThat(notices.getValue()).allMatch(n -> n.body().startsWith("콘서트 2회차 ")); // [P][T] 어느 회차인지
    }

    @Test
    void 추첨_시각_전이거나_이미_추첨했으면_하지_않는다() {
        lottery("READY", now.plusMinutes(1));
        assertThat(service.draw(LOTTERY, now)).isFalse();

        lottery("DRAWN", now.minusMinutes(1));
        assertThat(service.draw(LOTTERY, now)).isFalse();
        verify(mapper, never()).lockAvailableSeats(anyLong());
    }

    @Test
    void 승인_상태가_아닌_행사는_추첨하지_않는다() {
        // LOT-2: 정지·숨김 행사가 당첨 좌석을 잡거나 알림을 보내지 않게 한다 (W-03 배정과 같은 기준)
        lottery("CLOSED", now.minusMinutes(1));
        for (String status : List.of("SUSPENDED", "HIDDEN", "ENDED")) {
            when(saleMapper.findTicketingByEvent(EVENT)).thenReturn(new SaleTicketing(1L, EVENT, LAYOUT, "콘서트",
                    status, now.minusDays(3), now.plusDays(3), 4, 99L, now.plusDays(5), 2));

            assertThat(service.draw(LOTTERY, now)).isFalse();
        }
        verify(mapper, never()).findAppliedEntries(anyLong());
        verify(mapper, never()).lockAvailableSeats(anyLong());
        verify(mapper, never()).markDrawn(anyLong(), any());
        verify(notifications, never()).notifyAllAfterCommit(anyList());
    }

    @Test
    void 다른_서버가_추첨_중이면_건너뛴다() {
        when(mapper.lockLotterySkipLocked(LOTTERY)).thenReturn(null);
        assertThat(service.draw(LOTTERY, now)).isFalse();
    }
}
