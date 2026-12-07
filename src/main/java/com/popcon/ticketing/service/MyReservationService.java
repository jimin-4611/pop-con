package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.AfterSaleDtos.CancelResult;
import com.popcon.ticketing.dto.AfterSaleDtos.Refund;
import com.popcon.ticketing.dto.AfterSaleDtos.ReservationSeat;
import com.popcon.ticketing.dto.AfterSaleDtos.ReservationSummary;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.MyReservationMapper.CancelItem;
import com.popcon.ticketing.mapper.MyReservationMapper.ItemRow;
import com.popcon.ticketing.mapper.MyReservationMapper.RefundRow;
import com.popcon.ticketing.mapper.MyReservationMapper.ReservationRow;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * [T-09] 예매 내역, [T-10] 예매 취소.
 * 취소 처리 순서 (설계서 T-10): 환불 기록 → 좌석별 예매 취소 → 좌석 반환(규칙 2) → 티켓 무효. 한 트랜잭션이다.
 * PG 환불은 결제 서버가 환불 기록을 가져가 건별로 처리하고, 실패하면 다시 시도한다.
 * 잠금 순서: 예매 → 좌석별 예매 상세·티켓 → 좌석(seat_id 오름차순)
 */
@Service
@Profile("cluster")
public class MyReservationService {
    private static final Logger log = LoggerFactory.getLogger(MyReservationService.class);
    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyMMdd");

    private final MyReservationMapper mapper;
    private final TicketingBookingMapper bookingMapper;
    private final TicketMapper ticketMapper;
    private final SeatReturnService seatReturn;
    /** [N-03] 예매 취소 알림 (커밋 후) */
    private final ActivityNotifier notifier;

    public MyReservationService(MyReservationMapper mapper, TicketingBookingMapper bookingMapper,
                                TicketMapper ticketMapper, SeatReturnService seatReturn, ActivityNotifier notifier) {
        this.mapper = mapper;
        this.bookingMapper = bookingMapper;
        this.ticketMapper = ticketMapper;
        this.seatReturn = seatReturn;
        this.notifier = notifier;
    }

    public PageResponse<ReservationSummary> list(long memberId, PageRequest page) {
        long total = mapper.countMine(memberId);
        List<ReservationRow> rows = mapper.findMine(memberId, page.getOffset(), page.getSize());
        if (rows.isEmpty()) return new PageResponse<>(List.of(), total, page);
        List<Long> ids = rows.stream().map(ReservationRow::reservationId).toList();
        Map<Long, List<ItemRow>> items = mapper.findItems(ids, memberId).stream()
                .collect(Collectors.groupingBy(ItemRow::reservationId));
        Map<Long, List<RefundRow>> refunds = mapper.findRefunds(ids).stream()
                .collect(Collectors.groupingBy(RefundRow::reservationId));
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        return new PageResponse<>(rows.stream().map(row -> summary(row, items.getOrDefault(row.reservationId(), List.of()),
                refunds.getOrDefault(row.reservationId(), List.of()), now)).toList(), total, page);
    }

    /** 예매 번호 (T-08). 예매 ID로 만든다: PC + 예매일 + - + 예매 ID 6자리 */
    public static String reservationNo(long reservationId, LocalDateTime createdAt) {
        return "PC" + NO_DATE.format(createdAt) + "-" + String.format("%06d", reservationId);
    }

    /**
     * @param requestedItemIds 취소할 좌석(예매 상세 ID). null이면 확정 좌석 전체.
     *                         빈 목록은 전체 취소로 보지 않고 400 (되돌릴 수 없는 일이라 실수로 보낸 빈 목록이 전체 취소가 되지 않게)
     */
    @Transactional
    public CancelResult cancel(long memberId, long reservationId, List<Long> requestedItemIds) {
        if (requestedItemIds != null
                && (requestedItemIds.isEmpty() || requestedItemIds.stream().anyMatch(Objects::isNull))) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "취소할 좌석을 골라 주세요.");
        }
        LockedReservation reservation = bookingMapper.lockReservation(reservationId);
        if (reservation == null || reservation.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        }
        if (!"CONFIRMED".equals(reservation.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "취소할 수 있는 예매가 아니에요.");
        }
        ReservationRow row = mapper.findOne(reservationId);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        if (!now.isBefore(cancelDeadline(row))) {
            throw new BookingException(HttpStatus.CONFLICT, "취소 기한(공연 시작 " + Policy.CANCEL_DEADLINE_HOURS
                    + "시간 전)이 지났어요. 양도만 할 수 있어요.");
        }
        List<Long> itemIds = requestedItemIds == null
                ? mapper.findConfirmedItemIds(reservationId)
                : requestedItemIds.stream().distinct().sorted().toList();
        if (itemIds.isEmpty()) throw new BookingException(HttpStatus.CONFLICT, "취소할 좌석이 없어요.");

        List<CancelItem> items = mapper.lockItemsForCancel(reservationId, itemIds);
        if (items.size() != itemIds.size()) throw new BookingException(HttpStatus.BAD_REQUEST, "이 예매의 좌석이 아니에요.");
        for (CancelItem item : items) {
            if (!"CONFIRMED".equals(item.status())) {
                throw new BookingException(HttpStatus.CONFLICT, "이미 취소된 좌석이 있어요.");
            }
            if ("TRANSFERRING".equals(item.ticketStatus())) {
                throw new BookingException(HttpStatus.CONFLICT, "양도 진행 중인 좌석은 취소할 수 없어요. 양도를 먼저 철회해 주세요.");
            }
            if ("USED".equals(item.ticketStatus())) {
                throw new BookingException(HttpStatus.CONFLICT, "이미 입장한 좌석은 취소할 수 없어요.");
            }
        }

        Long paymentId = mapper.findPaymentIdForReservation(reservationId);
        if (paymentId == null) {
            log.error("[T-10] 확정 예매의 승인 결제가 없음 reservationId={}", reservationId);
            throw new BookingException(HttpStatus.CONFLICT, "결제 기록을 찾지 못해 취소할 수 없어요. 고객센터에 문의해 주세요.");
        }
        int amount = items.stream().mapToInt(CancelItem::unitPrice).sum();
        int fee = CancelFeePolicy.fee(amount, row.createdAt(), row.showStartsAt(), now);
        mapper.insertRefund(paymentId, "CANCEL", amount - fee, fee, reservationId, null);

        mapper.cancelItems(itemIds);
        List<Long> seatIds = items.stream().map(CancelItem::seatId).toList();
        bookingMapper.lockSeatsByIds(seatIds);
        seatReturn.returnBookedSeats(reservation.eventId(), seatIds);
        ticketMapper.voidByItems(itemIds);

        String status = "CONFIRMED";
        if (mapper.findConfirmedItemIds(reservationId).isEmpty()) {
            bookingMapper.updateReservationStatus(reservationId, "CONFIRMED", "CANCELLED");
            status = "CANCELLED";
        }
        // [N-03] 입장권 취소처럼 좌석 예매 취소도 알린다 (커밋 후, 공통 규칙 9)
        notifier.bookingCancelled(memberId, reservation.eventId(), itemIds.size(), amount - fee);
        log.info("[T-10] 예매 취소 reservationId={} items={} refund={} fee={}", reservationId, itemIds, amount - fee, fee);
        return new CancelResult(reservationId, status, amount - fee, fee);
    }

    private static LocalDateTime cancelDeadline(ReservationRow row) {
        return row.showStartsAt().minusHours(Policy.CANCEL_DEADLINE_HOURS);
    }

    private static ReservationSummary summary(ReservationRow row, List<ItemRow> items, List<RefundRow> refunds,
                                              LocalDateTime now) {
        LocalDateTime cancelDeadline = cancelDeadline(row);
        LocalDateTime transferDeadline = row.showStartsAt().minusHours(Policy.TRANSFER_DEADLINE_HOURS);
        List<ReservationSeat> seats = items.stream().map(item -> {
            boolean issued = "CONFIRMED".equals(item.status()) && "ISSUED".equals(item.ticketStatus());
            boolean received = Boolean.TRUE.equals(item.receivedByTransfer());
            return new ReservationSeat(item.reservationItemId(), item.seatName(), item.unitPrice(), item.status(),
                    item.ticketId(), item.ticketStatus(), received, item.transferId(), item.transferStatus(),
                    item.transferPartnerNickname(), item.transferExpiresAt(),
                    issued && now.isBefore(cancelDeadline),
                    issued && !received && now.isBefore(transferDeadline));
        }).toList();
        List<Refund> refundViews = refunds.stream()
                .map(r -> new Refund(r.reason(), r.amount(), r.fee(), r.status(), r.requestedAt())).toList();
        return new ReservationSummary(row.reservationId(), reservationNo(row.reservationId(), row.createdAt()),
                row.ticketingId(), row.eventTitle(), row.venue(), row.showStartsAt(), row.status(), row.totalAmount(),
                row.createdAt(), cancelDeadline, transferDeadline, seats, refundViews, row.roundNo(),
                !now.isBefore(cancelDeadline), !now.isBefore(transferDeadline),
                CancelFeePolicy.percent(row.createdAt(), now));
    }
}
