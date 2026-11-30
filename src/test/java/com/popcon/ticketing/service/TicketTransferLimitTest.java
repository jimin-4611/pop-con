package com.popcon.ticketing.service;

import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper.TicketEvent;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** [T-21] 받는 사람 한도는 공통 규칙 4의 보유 매수(그룹 예매 자리 포함)로 센다 */
class TicketTransferLimitTest {
    private static final long RECIPIENT = 4L;
    private static final long EVENT = 7L;
    private static final LocalDateTime SHOW = LocalDateTime.of(2026, 12, 20, 19, 0);

    @Test
    @SuppressWarnings("unchecked")
    void 그룹_예매_자리까지_합쳐_한도를_넘으면_양도를_받을_수_없다() {
        TicketingBookingMapper booking = mock(TicketingBookingMapper.class);
        when(booking.countActiveSeats(RECIPIENT, EVENT)).thenReturn(3);
        ObjectProvider<HoldingCountContributor> contributors = mock(ObjectProvider.class);
        // 참여 중인 OPEN 그룹 예매 자리 1개 (GroupBookingHoldingCount)
        when(contributors.orderedStream()).thenAnswer(invocation -> Stream.of((HoldingCountContributor) (m, e) -> 1));
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        TicketTransferService service = new TicketTransferService(mock(TicketTransferMapper.class), mock(TicketMapper.class),
                booking, mock(MyReservationMapper.class), mock(TicketIssuer.class), hooks, mock(ActivityNotifier.class),
                new HoldingCountService(booking, contributors));
        TicketEvent event = new TicketEvent(EVENT, null, 4, SHOW, SHOW.plusHours(2));

        assertThatThrownBy(() -> service.checkRecipientLimit(RECIPIENT, event, 1))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        when(booking.countActiveSeats(RECIPIENT, EVENT)).thenReturn(2);
        assertThatCode(() -> service.checkRecipientLimit(RECIPIENT, event, 1)).doesNotThrowAnyException();
    }
}
