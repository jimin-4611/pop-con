package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * [T-13] 좌석 반환 (공통 규칙 2). 좌석을 AVAILABLE로 바꾸는 코드는 이 서비스에만 둔다.
 * 호출하는 쪽 트랜잭션 안에서, 좌석을 seat_id 오름차순으로 이미 잠근 상태에서 부른다.
 * [W-03] AVAILABLE로 바꾸기 전에 {@link SeatReturnListener} 빈(대기열 배정 등)을 먼저 거치고,
 * 리스너가 가져가지 않은 좌석만 AVAILABLE로 바꾼다. 리스너가 없으면 예전과 똑같이 바로 바꾼다.
 */
@Service
@Profile("cluster")
public class SeatReturnService {
    private static final Logger log = LoggerFactory.getLogger(SeatReturnService.class);

    private final TicketingBookingMapper mapper;
    private final ObjectProvider<SeatReturnListener> listeners;

    public SeatReturnService(TicketingBookingMapper mapper, ObjectProvider<SeatReturnListener> listeners) {
        this.mapper = mapper;
        this.listeners = listeners;
    }

    /** 선점 만료·포기·결제 실패로 반환 */
    public int returnHeldSeats(long eventId, List<Long> seatIds, long memberId) {
        if (seatIds.isEmpty()) return 0;
        List<Long> remaining = offerToListeners(eventId, seatIds,
                seat -> "HOLD".equals(seat.status()) && Objects.equals(seat.holdMemberId(), memberId));
        return remaining.isEmpty() ? 0 : mapper.releaseSeats(remaining, memberId);
    }

    /** [T-10] 예매 취소로 반환 */
    public int returnBookedSeats(long eventId, List<Long> seatIds) {
        if (seatIds.isEmpty()) return 0;
        List<Long> remaining = offerToListeners(eventId, seatIds, seat -> "BOOKED".equals(seat.status()));
        return remaining.isEmpty() ? 0 : mapper.returnBookedSeats(remaining);
    }

    /**
     * 리스너에게 반환될 좌석을 먼저 넘기고, 아무도 가져가지 않은 좌석을 돌려준다.
     * 리스너가 없으면 좌석을 다시 조회하지 않고 그대로 돌려준다 (예전 동작과 같다).
     * 리스너가 있으면 실제로 반환될 상태의 좌석만 넘긴다. 잠금은 호출 쪽이 이미 잡았으므로 같은 트랜잭션에서 바로 통과한다.
     */
    private List<Long> offerToListeners(long eventId, List<Long> seatIds, Predicate<LockedSeat> returnable) {
        List<SeatReturnListener> chain = listeners.orderedStream().toList();
        if (chain.isEmpty()) return seatIds;

        List<Long> remaining = new ArrayList<>(mapper.lockSeatsByIds(seatIds).stream()
                .filter(returnable).map(LockedSeat::seatId).sorted().toList());
        for (SeatReturnListener listener : chain) {
            if (remaining.isEmpty()) break;
            List<Long> claimed = listener.beforeSeatsReturned(eventId, List.copyOf(remaining));
            if (claimed == null || claimed.isEmpty()) continue;
            Set<Long> claimedSet = new HashSet<>(claimed);
            if (!remaining.containsAll(claimedSet)) {
                log.warn("[T-13] 반환 대상이 아닌 좌석을 가져갔다고 함 listener={} eventId={} offered={} claimed={}",
                        listener.getClass().getName(), eventId, remaining, claimed);
            }
            remaining.removeIf(claimedSet::contains);
            log.info("[T-13] 반환 좌석을 리스너가 가져감 listener={} eventId={} seats={}",
                    listener.getClass().getSimpleName(), eventId, claimedSet);
        }
        return remaining;
    }
}
