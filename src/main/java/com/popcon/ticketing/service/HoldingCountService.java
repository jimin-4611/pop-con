package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * [T-06][T-20] 공통 규칙 4: 한 회차에서 회원의 보유 매수.
 * (확정 + 선점) + 수락 대기 중 양도 + {@link HoldingCountContributor}(그룹 예매 선택, 구매권 등)의 합.
 * 매수 제한 검사(선점, 그룹 예매 참여·좌석 배정)는 모두 이 값을 쓴다. 회원 행을 잠근 뒤에 부른다.
 */
@Component
@Profile("cluster")
public class HoldingCountService {
    private final TicketingBookingMapper mapper;
    private final ObjectProvider<HoldingCountContributor> contributors;

    public HoldingCountService(TicketingBookingMapper mapper, ObjectProvider<HoldingCountContributor> contributors) {
        this.mapper = mapper;
        this.contributors = contributors;
    }

    public int ownedSeats(long memberId, long eventId) {
        int owned = mapper.countActiveSeats(memberId, eventId) + mapper.countIncomingTransfers(memberId, eventId);
        for (HoldingCountContributor contributor : contributors.orderedStream().toList()) {
            owned += contributor.countHoldings(memberId, eventId);
        }
        return owned;
    }
}
