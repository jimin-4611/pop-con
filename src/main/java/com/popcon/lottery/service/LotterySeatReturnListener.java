package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.WinSeatRow;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.service.SeatReturnListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * [L-04] 반환되는 좌석에 남은 당첨 좌석 정리. 대기열 배정(WaitlistAssignmentListener, @Order 20)보다 먼저 돈다.
 * 결제 기한이 남았으면(결제 실패·이전 선점 정리로 돌아온 경우) 당첨자에게 결제 기한까지 다시 잡아 준다 (가져감).
 * 기한이 지났으면 RETURNED·FORFEITED로 끝내고 가져가지 않는다 → 다음 리스너(대기열)가 받는다.
 */
@Component
@Profile("cluster")
@Order(10)
public class LotterySeatReturnListener implements SeatReturnListener {
    private static final Logger log = LoggerFactory.getLogger(LotterySeatReturnListener.class);

    private final LotteryMapper mapper;
    private final TicketingBookingMapper bookingMapper;

    public LotterySeatReturnListener(LotteryMapper mapper, TicketingBookingMapper bookingMapper) {
        this.mapper = mapper;
        this.bookingMapper = bookingMapper;
    }

    @Override
    public List<Long> beforeSeatsReturned(long eventId, List<Long> seatIds) {
        List<WinSeatRow> active = mapper.findActiveWinSeatsBySeats(seatIds);
        if (active.isEmpty()) return List.of();
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        Map<Long, LockedSeat> seats = bookingMapper.lockSeatsByIds(seatIds).stream()
                .collect(Collectors.toMap(LockedSeat::seatId, Function.identity()));
        List<Long> reclaimed = new ArrayList<>();
        Set<Long> ended = new HashSet<>();
        for (WinSeatRow win : active) {
            LockedSeat seat = seats.get(win.seatId());
            boolean heldByWinner = seat != null && "HOLD".equals(seat.status())
                    && Objects.equals(seat.holdMemberId(), win.memberId());
            if (heldByWinner && win.payDeadlineAt() != null && win.payDeadlineAt().isAfter(now)) {
                mapper.resetHoldExpiry(List.of(win.seatId()), win.memberId(), win.payDeadlineAt());
                reclaimed.add(win.seatId());
                continue;
            }
            mapper.closeWinSeats(List.of(win.winSeatId()), "RETURNED");
            ended.add(win.entryId());
        }
        for (long entryId : ended) {
            if (mapper.countActiveWinSeats(entryId) > 0) continue;
            mapper.updateEntryStatus(entryId, "WON", mapper.countPaidWinSeats(entryId) > 0 ? "PAID" : "FORFEITED");
        }
        if (!reclaimed.isEmpty()) log.info("[L-04] 당첨 좌석을 당첨자에게 다시 잡음 eventId={} seats={}", eventId, reclaimed);
        if (!ended.isEmpty()) log.info("[L-04] 반환되는 당첨 좌석 정리 eventId={} entries={}", eventId, ended);
        return reclaimed;
    }
}
