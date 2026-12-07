package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.SeatStatus;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-06] 좌석 현황 조회(폴링)는 회차 정보·좌석 상태를 잠깐 캐시해 요청마다 DB를 읽지 않는다.
 * 선점(hold)은 캐시를 쓰지 않고 매번 DB에서 회차 정보를 읽는다 (요청당 한 번).
 */
class SeatStatusCacheTest {
    private static final long TICKETING = 1L;
    private static final long LAYOUT = 9L;
    private static final long MEMBER = 3L;
    private static final LocalDateTime NOW = LocalDateTime.now(Policy.ZONE);

    private TicketingBookingMapper mapper;
    private TicketingWaitingRoomRepository waitingRoom;
    private BookingGuardRepository guard;
    private SeatHoldWriter writer;
    private SeatHoldService service;

    @BeforeEach
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        waitingRoom = mock(TicketingWaitingRoomRepository.class);
        guard = mock(BookingGuardRepository.class);
        writer = mock(SeatHoldWriter.class);
        when(guard.tryAcquireHoldRate(anyLong(), anyLong())).thenReturn(true);
        when(waitingRoom.isAdmitted(eq(TICKETING), eq(MEMBER), anyLong())).thenReturn(true);
        when(mapper.findBookingTicketing(TICKETING)).thenReturn(ticketing(true));
        when(mapper.findSeatStatuses(eq(LAYOUT), any()))
                .thenReturn(List.of(new SeatStatus(10L, "AVAILABLE"), new SeatStatus(11L, "HOLD")));
        service = new SeatHoldService(mapper, waitingRoom, guard, writer);
    }

    private static BookingTicketing ticketing(boolean useWaitingRoom) {
        return new BookingTicketing(TICKETING, 7L, LAYOUT, NOW.minusHours(1), NOW.plusHours(1), 4, null,
                NOW.plusDays(3), useWaitingRoom);
    }

    @Test
    void 좌석_현황을_연달아_물어도_DB는_한_번만_읽는다() {
        for (int i = 0; i < 50; i++) {
            assertThat(service.seatStatuses(TICKETING, MEMBER)).extracting(SeatStatus::seatId).containsExactly(10L, 11L);
        }

        verify(mapper, times(1)).findBookingTicketing(TICKETING);
        verify(mapper, times(1)).findSeatStatuses(eq(LAYOUT), any());
        // 입장 여부(Redis)는 회원마다 다르므로 요청마다 본다
        verify(waitingRoom, times(50)).isAdmitted(eq(TICKETING), eq(MEMBER), anyLong());
    }

    @Test
    void 캐시_시간이_지나면_좌석_상태를_다시_읽는다() throws Exception {
        service.seatStatuses(TICKETING, MEMBER);
        when(mapper.findSeatStatuses(eq(LAYOUT), any())).thenReturn(List.of(new SeatStatus(10L, "BOOKED")));

        Thread.sleep(Policy.SEAT_STATUS_CACHE_MILLIS + 200);

        assertThat(service.seatStatuses(TICKETING, MEMBER)).extracting(SeatStatus::status).containsExactly("BOOKED");
    }

    @Test
    void 입장하지_않은_회원은_캐시가_있어도_좌석_현황을_못_본다() {
        service.seatStatuses(TICKETING, MEMBER);

        assertThatThrownBy(() -> service.seatStatuses(TICKETING, 99L))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void 일반예매는_입장_기록_없이_보고_회차_정보는_한_번만_읽는다() {
        when(mapper.findBookingTicketing(TICKETING)).thenReturn(ticketing(false));

        assertThat(service.seatStatuses(TICKETING, 99L)).hasSize(2);

        verify(mapper, times(1)).findBookingTicketing(TICKETING);
    }

    /** BBC-1: 없거나 공개되지 않은 회차(findBookingTicketing이 null)는 입장 여부와 관계없이 404 */
    @Test
    void 없거나_공개되지_않은_회차는_입장_여부와_관계없이_404() {
        when(mapper.findBookingTicketing(TICKETING)).thenReturn(null);

        assertThatThrownBy(() -> service.seatStatuses(TICKETING, MEMBER))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.seatStatuses(TICKETING, 99L))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.hold(TICKETING, 99L, List.of(10L)))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(mapper, never()).findSeatStatuses(anyLong(), any());
    }

    /** BBC-1: 대기실에 들어온 적 없는 회원에게 "입장 시간이 지났어요"라고 하지 않는다 */
    @Test
    void 대기실에_입장하지_않은_회원은_먼저_입장하라고_안내한다() {
        assertThatThrownBy(() -> service.seatStatuses(TICKETING, 99L))
                .isInstanceOfSatisfying(BookingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo("대기실에 먼저 입장해 주세요.");
                });
    }

    @Test
    void 입장_허용이_만료된_회원은_입장_시간이_지났다고_안내한다() {
        when(waitingRoom.hasExpiredAdmission(eq(TICKETING), eq(99L), anyLong())).thenReturn(true);

        assertThatThrownBy(() -> service.hold(TICKETING, 99L, List.of(10L)))
                .isInstanceOfSatisfying(BookingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo("입장 시간이 지났어요. 대기실에서 다시 입장해 주세요.");
                });
        verify(writer, never()).hold(any(), anyLong(), any(), any());
    }

    /** 선점은 판매 시간·매수 제한을 캐시가 아닌 DB 값으로 본다. 일반예매(입장 기록 없음)도 요청당 한 번만 읽는다 */
    @Test
    void 선점은_회차_정보를_캐시하지_않고_요청당_한_번_읽는다() {
        when(mapper.findBookingTicketing(TICKETING)).thenReturn(ticketing(false));
        service.seatStatuses(TICKETING, 99L);

        service.hold(TICKETING, 99L, List.of(10L));
        service.hold(TICKETING, 99L, List.of(10L));

        // 좌석 현황 1번(캐시) + 선점 2번
        verify(mapper, times(3)).findBookingTicketing(TICKETING);
        verify(writer, times(2)).hold(any(), eq(99L), eq(List.of(10L)), any());
    }
}
