package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-06][T-20] 공통 규칙 4 보유 매수: 확정·선점 + 받는 양도 + 그룹 예매 선택·구매권(HoldingCountContributor) */
class HoldingCountServiceTest {
    private static final long MEMBER = 3L;
    private static final long EVENT = 7L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 20, 0);

    private TicketingBookingMapper mapper;
    private final List<HoldingCountContributor> contributors = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mapper = mock(TicketingBookingMapper.class);
        when(mapper.findBookingMember(MEMBER)).thenReturn(new TicketingBookingMapper.BookingMember(MEMBER, "ACTIVE", true));
        contributors.clear();
    }

    @SuppressWarnings("unchecked")
    private HoldingCountService service() {
        ObjectProvider<HoldingCountContributor> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> contributors.stream());
        return new HoldingCountService(mapper, provider);
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<TicketingSaleHook> noSaleHooks() {
        ObjectProvider<TicketingSaleHook> provider = mock(ObjectProvider.class);
        when(provider.orderedStream()).thenAnswer(invocation -> java.util.stream.Stream.empty());
        return provider;
    }

    @Test
    void 기여자가_없으면_예매와_양도만_센다() {
        when(mapper.countActiveSeats(MEMBER, EVENT)).thenReturn(2);
        when(mapper.countIncomingTransfers(MEMBER, EVENT)).thenReturn(1);
        assertThat(service().ownedSeats(MEMBER, EVENT)).isEqualTo(3);
    }

    @Test
    void 그룹_예매_선택과_구매권을_더한다() {
        when(mapper.countActiveSeats(MEMBER, EVENT)).thenReturn(1);
        contributors.add((memberId, eventId) -> 1);   // 그룹 예매 참여 자리
        contributors.add((memberId, eventId) -> 2);   // 구매권 (다른 파트가 나중에 구현)
        assertThat(service().ownedSeats(MEMBER, EVENT)).isEqualTo(4);
    }

    @Test
    void 선점할_때_그룹_예매_자리까지_합쳐_한도를_넘으면_거절한다() {
        when(mapper.countActiveSeats(MEMBER, EVENT)).thenReturn(2);
        contributors.add((memberId, eventId) -> 1);
        SeatHoldWriter writer = new SeatHoldWriter(mapper, mock(SeatReturnService.class), service(), noSaleHooks());
        when(mapper.findReleasablePendingIds(MEMBER, EVENT)).thenReturn(List.of());
        var ticketing = new BookingTicketing(1L, EVENT, 9L, NOW.minusHours(1), NOW.plusHours(1), 4, null, NOW.plusDays(3));

        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L, 11L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("이미 3매");
        verify(mapper, never()).lockSeats(anyLong(), any());
        // 한도 안이면 좌석 잠금까지 간다
        when(mapper.lockSeats(9L, List.of(10L))).thenReturn(List.of());
        assertThatThrownBy(() -> writer.hold(ticketing, MEMBER, List.of(10L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("좌석이 아니에요");
        verify(mapper).lockSeats(9L, List.of(10L));
    }
}
