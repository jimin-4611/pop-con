package com.popcon.lottery.service;

import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.TicketingSaleHook;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * [L] 티켓팅 흐름에 끼어드는 추첨 규칙.
 * <ul>
 *   <li>공통 규칙 6: 추첨 회차는 대기실을 쓰지 않고, 좌석을 직접 고르는 선착순 예매도 받지 않는다 (좌석은 추첨으로만 배정)</li>
 *   <li>공통 규칙 4: 아직 예매로 만들지 않은 당첨 좌석도 보유 매수에 넣는다</li>
 *   <li>[L-04] 당첨 좌석으로 만든 예매가 확정되면 결제 완료</li>
 * </ul>
 * TODO(확인 필요): 추첨 뒤 남은 좌석(응모가 적거나 당첨 결제를 놓친 좌석 중 대기자가 없는 것)의 판매 방식.
 *                  지금은 직접 예매를 막으므로 대기열로만 다시 팔린다.
 */
@Component
@Profile("cluster")
@Order(10)
public class LotterySaleHook implements TicketingSaleHook {
    private final LotteryMapper mapper;
    private final WaitlistMapper saleMapper;
    private final LotteryWinService winService;

    public LotterySaleHook(LotteryMapper mapper, WaitlistMapper saleMapper, LotteryWinService winService) {
        this.mapper = mapper;
        this.saleMapper = saleMapper;
        this.winService = winService;
    }

    @Override
    public boolean allowsWaitingRoom(long ticketingId) {
        SaleTicketing ticketing = saleMapper.findTicketing(ticketingId);
        return ticketing == null || !isLottery(ticketing.eventId());
    }

    @Override
    public void beforeDirectHold(long eventId, long memberId) {
        LotteryRow lottery = mapper.findByEvent(eventId);
        if (lottery == null || "CANCELLED".equals(lottery.status())) return;
        // 추첨이 끝났으면 응모하라고 안내하지 않는다 (남은 좌석도 선착순 예매로 팔지 않는다)
        if ("DRAWN".equals(lottery.status()) || "COMPLETED".equals(lottery.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "추첨이 끝난 행사예요. 추첨 뒤 남은 좌석은 일반 예매로 팔지 않아요.");
        }
        throw new BookingException(HttpStatus.CONFLICT, "추첨으로 판매하는 행사예요. 추첨에 응모해 주세요.");
    }

    @Override
    public int extraHoldingSeats(long eventId, long memberId) {
        return mapper.countUnreservedWinSeats(memberId, eventId);
    }

    @Override
    public void afterReservationConfirmed(long reservationId, long eventId, long memberId) {
        winService.afterReservationConfirmed(reservationId);
    }

    private boolean isLottery(long eventId) {
        LotteryRow lottery = mapper.findByEvent(eventId);
        return lottery != null && !"CANCELLED".equals(lottery.status());
    }
}
