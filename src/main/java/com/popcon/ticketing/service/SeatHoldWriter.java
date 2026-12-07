package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.mapper.TicketingBookingMapper.NewReservation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [T-06] 선점 트랜잭션. 잠금 순서: 회원 행 → 좌석(seat_id 오름차순).
 * 같은 좌석에 동시에 100건이 오면 처음 잠근 한 건만 AVAILABLE을 보고, 나머지는 좌석 잠금을 기다리지 않고(NOWAIT) 409로 끝난다.
 */
@Service
@Profile("cluster")
public class SeatHoldWriter {
    private final TicketingBookingMapper mapper;

    private final SeatReturnService seatReturn;

    /** [W][L] 추첨 회차 직접 예매 금지, 구매권·당첨 좌석 보유 매수 (빈이 없으면 예전과 같다) */
    private final ObjectProvider<TicketingSaleHook> saleHooks;

    /** [T-07] 테스트 환경 전용 결제 건너뛰기를 화면에 알릴지 */
    @Value("${popcon.payment.allow-skip:false}")
    private boolean paymentSkipAllowed;

    public SeatHoldWriter(TicketingBookingMapper mapper, SeatReturnService seatReturn,
                          ObjectProvider<TicketingSaleHook> saleHooks) {
        this.mapper = mapper;
        this.seatReturn = seatReturn;
        this.saleHooks = saleHooks;
    }

    @Transactional
    public HoldResponse hold(BookingTicketing ticketing, long memberId, List<Long> seatIds, LocalDateTime now) {
        // 같은 회원이 여러 탭·여러 서버로 동시에 눌러도 매수 제한을 넘지 않게 회원 단위로 줄 세운다
        // 잠금과 예매 가능 확인(계정 상태·이메일 인증)을 한 문장으로 한다 (잠금 순서는 그대로: 회원 행 → 좌석)
        BookingMemberGate.requireBookable(mapper.lockBookingMember(memberId));
        saleHooks.orderedStream().forEach(hook -> hook.beforeDirectHold(ticketing.eventId(), memberId));
        // 설계서 T-06: 한 회원이 한 회차에 가지는 선점은 한 묶음. 새로 선점하면 결제 전인 이전 선점은 푼다
        releasePreviousHolds(memberId, ticketing.eventId());
        // 공통 규칙 4: 확정 + 선점 + 받는 양도 + 그룹 예매 선택(T-20) + 구매권·당첨 좌석([W][L]).
        // HoldingCountService.ownedSeats와 같은 합계를 한 문장으로 센다 (회원 행 잠금을 쥔 채 DB를 5번 오가지 않게)
        int owned = mapper.countOwnedSeats(memberId, ticketing.eventId());
        if (owned + seatIds.size() > ticketing.maxPerMember()) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "이 행사는 1인 " + ticketing.maxPerMember() + "매까지예요. 이미 " + owned + "매를 가지고 있어요.");
        }

        List<LockedSeat> seats;
        try {
            seats = mapper.lockSeats(ticketing.layoutId(), seatIds);
        } catch (DataAccessException e) {
            // NOWAIT: 다른 요청이 같은 좌석을 잡는 중. 기다리지 않고 바로 돌려보낸다 (이 트랜잭션은 롤백)
            if (!LockConflicts.isLockBusy(e)) throw e;
            throw new SeatTakenException("다른 분이 지금 이 좌석을 고르고 있어요.", seatIds);
        }
        if (seats.size() != seatIds.size()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "이 행사의 좌석이 아니에요.");
        }
        // 만료된 선점(HOLD)도 정리 스케줄러가 반환하기 전에는 고르지 않는다 (대기열 배정 등 반환 절차를 거치게)
        List<LockedSeat> takenSeats = seats.stream().filter(seat -> !"AVAILABLE".equals(seat.status())).toList();
        if (!takenSeats.isEmpty()) {
            List<Long> taken = takenSeats.stream().map(LockedSeat::seatId).toList();
            throw new SeatTakenException(takenMessage(memberId, ticketing.layoutId(), takenSeats), taken);
        }

        int total = seats.stream().mapToInt(LockedSeat::price).sum();
        var reservation = new NewReservation(memberId, ticketing.eventId(), total);
        mapper.insertReservation(reservation);
        mapper.insertReservationItems(reservation.reservationId, ticketing.eventId(), ticketing.layoutId(), seats);
        LocalDateTime expiresAt = now.plusMinutes(Policy.SEAT_HOLD_MINUTES);
        if (mapper.holdSeats(seatIds, memberId, expiresAt) != seatIds.size()) {
            throw new IllegalStateException("잠근 좌석을 선점하지 못했습니다: " + seatIds);
        }
        return new HoldResponse(reservation.reservationId, total, expiresAt, now, seatIds,
                ticketing.showStartsAt().minusHours(Policy.CANCEL_DEADLINE_HOURS), paymentSkipAllowed);
    }

    /**
     * [T-06] 고를 수 없는 좌석 안내. 내가 이미 예매한 좌석, 내가 잡아 둔 좌석(결제 중·구매권 등), 판매된 좌석,
     * 다른 분이 선점 중인 좌석을 나눠 말한다. 결제 전 내 이전 선점은 위에서 이미 풀었으므로 여기 남은 내 HOLD는 진행 중인 것이다
     */
    private String takenMessage(long memberId, long layoutId, List<LockedSeat> takenSeats) {
        List<Long> booked = takenSeats.stream().filter(seat -> "BOOKED".equals(seat.status()))
                .map(LockedSeat::seatId).toList();
        if (!booked.isEmpty() && !mapper.findMyConfirmedSeatIds(memberId, layoutId, booked).isEmpty()) {
            return "이미 예매한 내 좌석이에요. 내 티켓에서 확인해 주세요.";
        }
        if (takenSeats.stream().anyMatch(seat -> "HOLD".equals(seat.status())
                && Long.valueOf(memberId).equals(seat.holdMemberId()))) {
            return "이미 내가 잡아 둔 좌석이에요. 진행 중인 결제나 구매권에서 이어가 주세요.";
        }
        if (booked.size() == takenSeats.size()) return "이미 판매된 좌석이에요.";
        return "이미 다른 분이 선택한 좌석이에요.";
    }

    /** 결제가 시작되지 않은 이전 선점 묶음을 포기(CANCELLED) 처리하고 좌석을 반환한다. 잠금 순서: 예매 → 좌석 */
    private void releasePreviousHolds(long memberId, long eventId) {
        for (long reservationId : mapper.findReleasablePendingIds(memberId, eventId)) {
            var previous = mapper.lockReservation(reservationId);
            if (previous == null || !"PENDING".equals(previous.status()) || mapper.isPaymentInProgress(reservationId)) {
                continue;
            }
            List<Long> previousSeats = mapper.findItemSeatIds(reservationId, "PENDING");
            mapper.lockSeatsByIds(previousSeats);
            seatReturn.returnHeldSeats(eventId, previousSeats, memberId);
            mapper.updateItemStatus(reservationId, "PENDING", "CANCELLED");
            mapper.updateReservationStatus(reservationId, "PENDING", "CANCELLED");
        }
    }
}
