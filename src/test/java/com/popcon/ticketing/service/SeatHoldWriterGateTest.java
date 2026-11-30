package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingMember;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-06] 좌석 선점은 DB 기준 ACTIVE·이메일 인증 회원만 (다른 브라우저에서 탈퇴·정지돼도 세션만으로는 못 잡는다) */
class SeatHoldWriterGateTest {
    private static final long MEMBER = 3L;
    private static final long EVENT = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 20, 0);

    private TicketingBookingMapper mapper;
    private SeatHoldWriter writer;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        ObjectProvider<HoldingCountContributor> contributors = mock(ObjectProvider.class);
        when(contributors.orderedStream()).thenAnswer(invocation -> Stream.empty());
        writer = new SeatHoldWriter(mapper, mock(SeatReturnService.class), new HoldingCountService(mapper, contributors), hooks);
    }

    @ParameterizedTest
    @CsvSource({"ACTIVE,false", "WITHDRAWN,true", "SUSPENDED,true"})
    void 예매할_수_없는_회원이면_좌석을_잠그지_않고_403(String status, boolean emailVerified) {
        when(mapper.findBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, status, emailVerified));
        var ticketing = new BookingTicketing(1L, EVENT, 9L, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L), NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper).lockMember(MEMBER);
        verify(mapper, never()).lockSeats(anyLong(), any());
        verify(mapper, never()).insertReservation(any());
    }
}
