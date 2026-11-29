package com.popcon.ticketing.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * [T-20][W][L] 공통 규칙 4: 대기열·추첨이 {@link TicketingSaleHook#extraHoldingSeats}로 알려 주는
 * 구매권·당첨 좌석 매수를 {@link HoldingCountService} 합계에 넣는다.
 * 선점(T-06)과 그룹 예매(T-20) 모두 HoldingCountService 하나로 매수를 검사하게 하려고 둔 연결 빈이다.
 */
@Component
@Profile("cluster")
public class SaleHookHoldingContributor implements HoldingCountContributor {
    private final ObjectProvider<TicketingSaleHook> saleHooks;

    public SaleHookHoldingContributor(ObjectProvider<TicketingSaleHook> saleHooks) {
        this.saleHooks = saleHooks;
    }

    @Override
    public int countHoldings(long memberId, long eventId) {
        return saleHooks.orderedStream().mapToInt(hook -> hook.extraHoldingSeats(eventId, memberId)).sum();
    }
}
