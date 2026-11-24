package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * [T-13] 좌석 반환 (공통 규칙 2). 좌석을 AVAILABLE로 바꾸는 코드는 이 서비스에만 둔다.
 * 호출하는 쪽 트랜잭션 안에서, 좌석을 seat_id 오름차순으로 이미 잠근 상태에서 부른다.
 * TODO(확인 필요): 대기열 배정(W-03)이 생기면 AVAILABLE로 바꾸기 전에 WaitlistService.onSeatsReleased를 먼저 거친다
 */
@Service
@Profile("cluster")
public class SeatReturnService {
    private final TicketingBookingMapper mapper;

    public SeatReturnService(TicketingBookingMapper mapper) {
        this.mapper = mapper;
    }

    /** 선점 만료·포기·결제 실패로 반환 */
    public int returnHeldSeats(List<Long> seatIds, long memberId) {
        return seatIds.isEmpty() ? 0 : mapper.releaseSeats(seatIds, memberId);
    }

    /** [T-10] 예매 취소로 반환 */
    public int returnBookedSeats(List<Long> seatIds) {
        return seatIds.isEmpty() ? 0 : mapper.returnBookedSeats(seatIds);
    }
}
