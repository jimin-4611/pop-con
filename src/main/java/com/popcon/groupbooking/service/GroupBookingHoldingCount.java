package com.popcon.groupbooking.service;

import com.popcon.groupbooking.mapper.GroupBookingMapper;
import com.popcon.ticketing.service.HoldingCountContributor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * [T-20] 공통 규칙 4의 "그룹 예매 선택". 좌석 배정 전(OPEN) 그룹에 참여 중이면 1매로 센다.
 * 좌석이 배정되면 그 사람 이름의 예매(reservation_item PENDING)가 생기므로 여기서는 빼고 센다 (두 번 세지 않기).
 */
@Component
@Profile("cluster")
public class GroupBookingHoldingCount implements HoldingCountContributor {
    private final GroupBookingMapper groups;

    public GroupBookingHoldingCount(GroupBookingMapper groups) {
        this.groups = groups;
    }

    @Override
    public int countHoldings(long memberId, long eventId) {
        return groups.countHoldingSlots(memberId, eventId);
    }
}
