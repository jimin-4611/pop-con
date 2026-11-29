package com.popcon.waitlist.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.TicketingSaleHook;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 공통 규칙 4: 한 회차의 보유 매수 = 확정 + 선점(예매 PENDING) + 수락 대기 양도 + 구매권·당첨 좌석(아직 예매로 만들지 않은 것).
 * TODO(확인 필요): 그룹 예매 선택 좌석은 그룹 예매 기능이 {@link TicketingSaleHook#extraHoldingSeats}로 더하면 함께 들어간다.
 */
@Component
@Profile("cluster")
public class MemberHoldingCounter {
    private final TicketingBookingMapper bookingMapper;
    private final ObjectProvider<TicketingSaleHook> saleHooks;

    public MemberHoldingCounter(TicketingBookingMapper bookingMapper, ObjectProvider<TicketingSaleHook> saleHooks) {
        this.bookingMapper = bookingMapper;
        this.saleHooks = saleHooks;
    }

    public int count(long eventId, long memberId) {
        return bookingMapper.countActiveSeats(memberId, eventId)
                + bookingMapper.countIncomingTransfers(memberId, eventId)
                + saleHooks.orderedStream().mapToInt(hook -> hook.extraHoldingSeats(eventId, memberId)).sum();
    }
}
