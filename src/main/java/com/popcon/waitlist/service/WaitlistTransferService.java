package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelResult;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.MyReservationMapper.CancelItem;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.TicketRow;
import com.popcon.ticketing.mapper.TicketTransferMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper.TicketEvent;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [W][T-21] 대기열 양도: 대기자가 있는 회차의 티켓을 지정 양도 대신 대기열로 넘긴다.
 * 티켓 1장을 수수료 없이 전액 환불하고 좌석을 반환한다. 반환 훅(W-03)이 같은 트랜잭션에서 다음 대기자에게 구매권을 준다.
 * 양도 마감(공연 시작 3시간 전)까지, 양도받지 않은 티켓만 가능하다 (지정 양도와 같은 조건). 취소 기한(24시간 전)이 지나도 된다.
 * 잠금 순서는 예매 취소(T-10)와 같다: 예매 → 좌석별 예매 상세·티켓 → 좌석.
 * TODO(확인 필요): 설계서의 대기열 양도가 "대기자가 결제한 뒤에 양도인 환불"이라면, 지금처럼 바로 환불하지 않고
 *                  구매권 결제 확정 때 환불하도록 바꿔야 한다. 환불 사유도 CANCEL을 그대로 쓴다 (payment_refund.reason 값 추가 필요 여부).
 */
@Service
@Profile("cluster")
public class WaitlistTransferService {
    private static final Logger log = LoggerFactory.getLogger(WaitlistTransferService.class);

    private final WaitlistMapper mapper;
    private final TicketMapper ticketMapper;
    private final TicketTransferMapper transferMapper;
    private final TicketingBookingMapper bookingMapper;
    private final MyReservationMapper reservationMapper;
    private final SeatReturnService seatReturn;

    public WaitlistTransferService(WaitlistMapper mapper, TicketMapper ticketMapper, TicketTransferMapper transferMapper,
                                   TicketingBookingMapper bookingMapper, MyReservationMapper reservationMapper,
                                   SeatReturnService seatReturn) {
        this.mapper = mapper;
        this.ticketMapper = ticketMapper;
        this.transferMapper = transferMapper;
        this.bookingMapper = bookingMapper;
        this.reservationMapper = reservationMapper;
        this.seatReturn = seatReturn;
    }

    @Transactional
    public CancelResult transferToWaitlist(long memberId, long ticketId) {
        TicketRow ticket = ticketMapper.findTicket(ticketId);
        if (ticket == null || ticket.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓을 찾을 수 없어요.");
        }
        if (ticket.receivedByTransfer()) {
            throw new BookingException(HttpStatus.CONFLICT, "양도받은 티켓은 다시 양도할 수 없어요.");
        }
        Long reservationId = transferMapper.findItemReservationId(ticket.reservationItemId());
        LockedReservation reservation = reservationId == null ? null : bookingMapper.lockReservation(reservationId);
        if (reservation == null || reservation.memberId() != memberId || !"CONFIRMED".equals(reservation.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "양도할 수 있는 예매가 아니에요.");
        }
        TicketEvent event = transferMapper.findTicketEvent(ticket.eventId());
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        if (!now.isBefore(event.showStartsAt().minusHours(Policy.TRANSFER_DEADLINE_HOURS))) {
            throw new BookingException(HttpStatus.CONFLICT, "양도 마감(공연 시작 " + Policy.TRANSFER_DEADLINE_HOURS + "시간 전)이 지났어요.");
        }
        if (!mapper.hasWaiting(ticket.eventId())) {
            throw new BookingException(HttpStatus.CONFLICT, "지금은 취소표를 기다리는 분이 없어요. 일반 양도나 취소를 이용해 주세요.");
        }

        List<Long> itemIds = List.of(ticket.reservationItemId());
        List<CancelItem> items = reservationMapper.lockItemsForCancel(reservationId, itemIds);
        if (items.size() != 1) throw new BookingException(HttpStatus.CONFLICT, "양도할 좌석을 찾지 못했어요.");
        CancelItem item = items.get(0);
        if (!"CONFIRMED".equals(item.status()) || !"ISSUED".equals(item.ticketStatus())) {
            throw new BookingException(HttpStatus.CONFLICT, "양도할 수 없는 티켓이에요. (" + item.ticketStatus() + ")");
        }
        Long paymentId = reservationMapper.findPaymentIdForReservation(reservationId);
        if (paymentId == null) {
            throw new BookingException(HttpStatus.CONFLICT, "결제 기록을 찾지 못해 양도할 수 없어요. 고객센터에 문의해 주세요.");
        }

        reservationMapper.insertRefund(paymentId, "CANCEL", item.unitPrice(), 0, reservationId, null);
        reservationMapper.cancelItems(itemIds);
        bookingMapper.lockSeatsByIds(List.of(item.seatId()));
        seatReturn.returnBookedSeats(reservation.eventId(), List.of(item.seatId()));
        ticketMapper.voidByItems(itemIds);
        String status = "CONFIRMED";
        if (reservationMapper.findConfirmedItemIds(reservationId).isEmpty()) {
            bookingMapper.updateReservationStatus(reservationId, "CONFIRMED", "CANCELLED");
            status = "CANCELLED";
        }
        log.info("[W][T-21] 대기열 양도 ticketId={} reservationId={} seatId={} refund={}", ticketId, reservationId,
                item.seatId(), item.unitPrice());
        return new CancelResult(reservationId, status, item.unitPrice(), 0);
    }
}
