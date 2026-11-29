package com.popcon.waitlist.service;

import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.TicketingSaleHook;
import com.popcon.waitlist.mapper.WaitlistMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * [W] 티켓팅 흐름에 끼어드는 대기열 규칙.
 * <ul>
 *   <li>공통 규칙 4: 아직 예매로 만들지 않은 구매권도 보유 매수에 넣는다</li>
 *   <li>[W-04] 구매권으로 만든 예매가 확정되면 구매 완료, 공통 규칙 5: 직접 예매하면 대기 자동 취소</li>
 *   <li>[T-21] 대기자가 있는 회차는 지정 양도 대신 대기열 양도만 (WaitlistTransferService)</li>
 * </ul>
 */
@Component
@Profile("cluster")
@Order(20)
public class WaitlistSaleHook implements TicketingSaleHook {
    private final WaitlistMapper mapper;
    private final WaitlistOfferService offerService;

    public WaitlistSaleHook(WaitlistMapper mapper, WaitlistOfferService offerService) {
        this.mapper = mapper;
        this.offerService = offerService;
    }

    @Override
    public int extraHoldingSeats(long eventId, long memberId) {
        return mapper.countUnreservedOffers(memberId, eventId);
    }

    @Override
    public void afterReservationConfirmed(long reservationId, long eventId, long memberId) {
        offerService.afterReservationConfirmed(reservationId, eventId, memberId);
    }

    /** TODO(확인 필요): 설계서의 "대기열 양도" 상세 (지금은 대기자가 1명이라도 있으면 지정 양도를 막는다) */
    @Override
    public void beforeDirectTransfer(long eventId, long senderMemberId) {
        if (mapper.hasWaiting(eventId)) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "취소표 대기자가 있는 행사는 지정 양도 대신 '대기열로 양도'만 할 수 있어요.");
        }
    }
}
