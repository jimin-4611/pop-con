package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.TicketRow;
import com.popcon.ticketing.mapper.TicketTransferMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper.TicketEvent;
import com.popcon.ticketing.mapper.TicketTransferMapper.TransferRow;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-21] 양도 수락(결제 시작)과 결제 서버까지 못 간 수락의 정리 (TKT-10) */
class TicketTransferAcceptTest {
    private static final long TRANSFER = 31L;
    private static final long TICKET = 41L;
    private static final long SENDER = 3L;
    private static final long RECIPIENT = 4L;
    private static final long EVENT = 7L;

    private TicketTransferMapper mapper;
    private TicketTransferService service;
    private final LocalDateTime now = LocalDateTime.now(Policy.ZONE);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketTransferMapper.class);
        TicketMapper tickets = mock(TicketMapper.class);
        TicketingBookingMapper booking = mock(TicketingBookingMapper.class);
        ObjectProvider<HoldingCountContributor> contributors = mock(ObjectProvider.class);
        when(contributors.orderedStream()).thenAnswer(invocation -> Stream.empty());
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        service = new TicketTransferService(mapper, tickets, booking, mock(MyReservationMapper.class),
                mock(TicketIssuer.class), hooks, mock(ActivityNotifier.class), new HoldingCountService(booking, contributors));
        when(tickets.findTicket(TICKET)).thenReturn(new TicketRow(TICKET, 51L, SENDER, EVENT, 61L, "TRANSFERRING", "s", false));
        when(mapper.findTicketEvent(EVENT)).thenReturn(new TicketEvent(EVENT, null, 4, now.plusDays(3), now.plusDays(3).plusHours(2)));
    }

    private TransferRow transfer(String status, LocalDateTime acceptedAt) {
        return new TransferRow(TRANSFER, TICKET, SENDER, RECIPIENT, 50000, status, now.plusHours(5), acceptedAt);
    }

    @Test
    void 처음_수락하면_결제_중으로_바꾸고_수락_시각을_적는다() {
        when(mapper.lockTransfer(TRANSFER)).thenReturn(transfer("PENDING", null));

        assertThat(service.prepareAccept(RECIPIENT, TRANSFER)).isTrue();
        verify(mapper).updateStatus(eq(TRANSFER), eq("PENDING"), eq("PAYING"), any());
    }

    @Test
    void 결제_중인_양도를_다시_수락하면_수락_시각을_새로_적는다() {
        // 예전 수락 시각이 남으면 만료 정리가 막 다시 연 결제를 수락 대기로 되돌린다
        when(mapper.lockTransfer(TRANSFER)).thenReturn(transfer("PAYING", now.minusMinutes(10)));

        assertThat(service.prepareAccept(RECIPIENT, TRANSFER)).isTrue();
        verify(mapper).updateStatus(eq(TRANSFER), eq("PAYING"), eq("PAYING"), any());
    }

    @Test
    void 결제_서버까지_못_간_수락은_수락_시각을_조건으로_되돌린다() {
        when(mapper.lockTransferSkipLocked(TRANSFER)).thenReturn(transfer("PAYING", now.minusMinutes(10)));
        when(mapper.revertStaleAccept(eq(TRANSFER), any())).thenReturn(1);

        assertThat(service.expire(TRANSFER, now)).isTrue();
        verify(mapper).revertStaleAccept(TRANSFER, now.minusMinutes(Policy.PAYMENT_LIMIT_MINUTES));
        verify(mapper, never()).updateStatus(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void 목록을_읽은_뒤_다시_수락됐으면_되돌리지_않는다() {
        // 잠근 행은 이미 새 수락 시각이라 조건부 UPDATE가 0행을 바꾼다
        when(mapper.lockTransferSkipLocked(TRANSFER)).thenReturn(transfer("PAYING", now));
        when(mapper.revertStaleAccept(eq(TRANSFER), any())).thenReturn(0);

        assertThat(service.expire(TRANSFER, now)).isFalse();
        verify(mapper, never()).updateStatus(anyLong(), anyString(), anyString(), any());
    }
}
