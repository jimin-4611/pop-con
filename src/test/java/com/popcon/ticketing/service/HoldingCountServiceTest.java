package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * [T-06][T-20] 공통 규칙 4 보유 매수: 확정·선점 + 받는 양도 + 그룹 예매 선택·구매권(HoldingCountContributor).
 * 선점(SeatHoldWriter)은 같은 합계를 한 문장(countOwnedSeats)으로 센다: SeatHoldWriterGateTest, HoldingCountSqlTest
 */
class HoldingCountServiceTest {
    private static final long MEMBER = 3L;
    private static final long EVENT = 7L;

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
}
