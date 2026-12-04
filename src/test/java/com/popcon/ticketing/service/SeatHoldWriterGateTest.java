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
        writer = new SeatHoldWriter(mapper, mock(SeatReturnService.class), hooks);
    }

    @ParameterizedTest
    @CsvSource({"ACTIVE,false", "WITHDRAWN,true", "SUSPENDED,true"})
    void 예매할_수_없는_회원이면_좌석을_잠그지_않고_403(String status, boolean emailVerified) {
        when(mapper.lockBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, status, emailVerified));
        var ticketing = new BookingTicketing(1L, EVENT, 9L, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L), NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper).lockBookingMember(MEMBER);
        verify(mapper, never()).lockSeats(anyLong(), any());
        verify(mapper, never()).insertReservation(any());
    }

    @org.junit.jupiter.api.Test
    void 없는_회원이면_403() {
        var ticketing = new BookingTicketing(1L, EVENT, 9L, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L), NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper, never()).lockSeats(anyLong(), any());
    }

    /** 잠금 순서: 회원 행(잠그면서 상태 확인) → 보유 매수(한 문장) → 좌석. 회원 조회·매수 조회를 따로 더 하지 않는다 */
    @org.junit.jupiter.api.Test
    void 회원_잠금과_확인은_한_문장_보유_매수도_한_문장으로_센다() {
        when(mapper.lockBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, "ACTIVE", true));
        when(mapper.countOwnedSeats(MEMBER, EVENT)).thenReturn(3);
        var ticketing = new BookingTicketing(1L, EVENT, 9L, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L, 11L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("이미 3매");
        verify(mapper, never()).lockSeats(anyLong(), any());

        when(mapper.lockSeats(9L, List.of(10L))).thenReturn(List.of());
        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("좌석이 아니에요");
        var order = org.mockito.Mockito.inOrder(mapper);
        order.verify(mapper).lockBookingMember(MEMBER);
        order.verify(mapper).countOwnedSeats(MEMBER, EVENT);
        order.verify(mapper).lockSeats(9L, List.of(10L));
        verify(mapper, never()).lockMember(anyLong());
        verify(mapper, never()).findBookingMember(anyLong());
        verify(mapper, never()).countActiveSeats(anyLong(), anyLong());
        verify(mapper, never()).countIncomingTransfers(anyLong(), anyLong());
    }
}
