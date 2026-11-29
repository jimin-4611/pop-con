package com.popcon.groupbooking.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.service.ReservationOutcomeListener;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** [T-20] 멤버의 결제 결과(T-08)를 그룹 상태에 반영한다. 그룹 예매가 아닌 예매는 그냥 지나간다 */
@Component
@Profile("cluster")
public class GroupBookingReservationListener implements ReservationOutcomeListener {
    private final GroupBookingWriter writer;

    public GroupBookingReservationListener(GroupBookingWriter writer) {
        this.writer = writer;
    }

    @Override
    public void afterConfirmed(LockedReservation reservation, LocalDateTime now) {
        writer.onReservationConfirmed(reservation, now);
    }

    @Override
    public void afterReleased(LockedReservation reservation, String status, LocalDateTime now) {
        writer.onReservationReleased(reservation, status, now);
    }
}
