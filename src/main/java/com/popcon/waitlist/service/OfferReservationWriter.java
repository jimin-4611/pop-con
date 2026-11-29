package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.mapper.TicketingBookingMapper.NewReservation;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * [W-04][L] 구매권·당첨 좌석으로 결제 전 예매(PENDING)를 만든다.
 * 좌석은 이미 그 회원의 HOLD(만료 = 구매권·결제 기한)라서, 이후 결제 준비·승인·확정은 일반 예매(T-07, T-08)와 똑같다.
 * 가격은 잠근 좌석 행의 값으로 서버가 계산한다. 좌석을 먼저 잠근 트랜잭션 안에서 부른다.
 */
@Component
@Profile("cluster")
public class OfferReservationWriter {
    private final TicketingBookingMapper bookingMapper;

    @Value("${popcon.payment.allow-skip:false}")
    private boolean paymentSkipAllowed;

    public OfferReservationWriter(TicketingBookingMapper bookingMapper) {
        this.bookingMapper = bookingMapper;
    }

    public long create(long memberId, SaleTicketing ticketing, List<LockedSeat> seats, LocalDateTime now) {
        if (seats.isEmpty() || seats.stream().anyMatch(seat -> !"HOLD".equals(seat.status())
                || !Objects.equals(seat.holdMemberId(), memberId)
                || seat.holdExpiresAt() == null || !seat.holdExpiresAt().isAfter(now))) {
            throw new BookingException(HttpStatus.CONFLICT, "좌석 상태가 바뀌었어요. 다시 불러와 주세요.");
        }
        int total = seats.stream().mapToInt(LockedSeat::price).sum();
        NewReservation reservation = new NewReservation(memberId, ticketing.eventId(), total);
        bookingMapper.insertReservation(reservation);
        bookingMapper.insertReservationItems(reservation.reservationId, ticketing.eventId(), ticketing.layoutId(), seats);
        return reservation.reservationId;
    }

    /** 일반 선점(T-06)과 같은 모양으로 돌려줘 화면이 같은 결제 화면을 쓴다 */
    public HoldResponse response(long reservationId, List<LockedSeat> seats, SaleTicketing ticketing, LocalDateTime now) {
        int total = seats.stream().mapToInt(LockedSeat::price).sum();
        LocalDateTime expiresAt = seats.stream().map(LockedSeat::holdExpiresAt).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(now);
        return new HoldResponse(reservationId, total, expiresAt, now,
                seats.stream().map(LockedSeat::seatId).sorted().toList(),
                ticketing.showStartsAt().minusHours(Policy.CANCEL_DEADLINE_HOURS), paymentSkipAllowed);
    }
}
