package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.WinSeatRow;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.service.OfferReservationLocks;
import com.popcon.waitlist.service.OfferReservationWriter;
import com.popcon.waitlist.service.WaitlistLinks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [L-04] 당첨 좌석 결제·포기·기한 초과.
 * <ul>
 *   <li>결제: 당첨 좌석(이미 당첨자 HOLD)으로 예매(PENDING)를 만들어 일반 결제 흐름(T-07)을 쓴다.
 *       승인되면 {@link #afterReservationConfirmed}가 당첨 좌석 PAID, 응모 PAID로 바꾼다.</li>
 *   <li>포기·기한 초과(24시간): 당첨 좌석 RETURNED, 응모 FORFEITED, 좌석은 SeatReturnService로 반환한다
 *       (반환 훅이 대기열을 먼저 거친다, 공통 규칙 2).</li>
 * </ul>
 * 잠금 순서: 예매 → 좌석(seat_id 오름차순) → 당첨 좌석 → 응모.
 */
@Service
@Profile("cluster")
public class LotteryWinService {
    private static final Logger log = LoggerFactory.getLogger(LotteryWinService.class);
    private static final String CHANGED = "당첨 좌석 상태가 바뀌었어요. 다시 불러와 주세요.";

    private final LotteryMapper mapper;
    private final WaitlistMapper saleMapper;
    private final TicketingBookingMapper bookingMapper;
    private final SeatReturnService seatReturn;
    private final OfferReservationWriter reservationWriter;
    private final NotificationService notifications;

    public LotteryWinService(LotteryMapper mapper, WaitlistMapper saleMapper, TicketingBookingMapper bookingMapper,
                             SeatReturnService seatReturn, OfferReservationWriter reservationWriter,
                             NotificationService notifications) {
        this.mapper = mapper;
        this.saleMapper = saleMapper;
        this.bookingMapper = bookingMapper;
        this.seatReturn = seatReturn;
        this.reservationWriter = reservationWriter;
        this.notifications = notifications;
    }

    @Transactional
    public HoldResponse purchase(long memberId, long entryId) {
        EntryRow entry = requireMine(memberId, entryId);
        if (!"WON".equals(entry.status())) throw new BookingException(HttpStatus.CONFLICT, "결제할 당첨 좌석이 없어요.");
        LocalDateTime now = now();
        if (entry.payDeadlineAt() == null || !now.isBefore(entry.payDeadlineAt())) {
            throw new BookingException(HttpStatus.CONFLICT, "당첨 결제 기한이 지났어요.");
        }
        List<WinSeatRow> peek = activeWinSeats(entryId);
        if (peek.isEmpty()) throw new BookingException(HttpStatus.CONFLICT, "결제할 당첨 좌석이 없어요.");
        SaleTicketing ticketing = ticketingOf(entry);

        Map<Long, String> reservations = OfferReservationLocks.lock(saleMapper, reservationIds(peek));
        List<Long> seatIds = peek.stream().map(WinSeatRow::seatId).sorted().toList();
        List<LockedSeat> seats = bookingMapper.lockSeatsByIds(seatIds);
        List<WinSeatRow> wins = mapper.lockActiveWinSeats(entryId);
        Long pending = OfferReservationLocks.pendingAfterSeats(saleMapper, reservationIds(wins), reservations, CHANGED);
        if (pending != null) return reservationWriter.response(pending, seats, ticketing, now);
        if (wins.isEmpty() || !wins.stream().map(WinSeatRow::seatId).sorted().toList().equals(seatIds)) {
            throw new BookingException(HttpStatus.CONFLICT, CHANGED);
        }
        long reservationId = reservationWriter.create(memberId, ticketing, seats, now);
        mapper.setWinSeatReservation(wins.stream().map(WinSeatRow::winSeatId).toList(), reservationId);
        log.info("[L-04] 당첨 좌석으로 예매 생성 entryId={} reservationId={} seats={}", entryId, reservationId, seatIds);
        return reservationWriter.response(reservationId, seats, ticketing, now);
    }

    @Transactional
    public void forfeit(long memberId, long entryId) {
        EntryRow entry = requireMine(memberId, entryId);
        if (!"WON".equals(entry.status())) throw new BookingException(HttpStatus.CONFLICT, "포기할 당첨 좌석이 없어요.");
        List<WinSeatRow> peek = activeWinSeats(entryId);
        Long pending = pendingReservation(peek);
        if (pending != null) {
            bookingMapper.lockReservation(pending);
            if (bookingMapper.isPaymentInProgress(pending)) {
                throw new BookingException(HttpStatus.CONFLICT, "결제가 진행 중이라 포기할 수 없어요.");
            }
        }
        if (!end(entry, peek, false, now())) {
            throw new BookingException(HttpStatus.CONFLICT, CHANGED);
        }
        if (pending != null && "PENDING".equals(saleMapper.findReservationStatus(pending))) {
            bookingMapper.updateItemStatus(pending, "PENDING", "CANCELLED");
            bookingMapper.updateReservationStatus(pending, "PENDING", "CANCELLED");
        }
        log.info("[L-04] 당첨 포기 entryId={} memberId={}", entryId, memberId);
    }

    /** 결제 기한 초과 정리 (스케줄러). 결제를 시작한 예매가 있으면 선점 만료 정리(T-06)와 반환 훅이 맡는다 */
    @Transactional
    public boolean expire(long entryId, LocalDateTime now) {
        EntryRow entry = mapper.findEntry(entryId);
        if (entry == null || !"WON".equals(entry.status()) || entry.payDeadlineAt() == null
                || now.isBefore(entry.payDeadlineAt())) {
            return false;
        }
        List<WinSeatRow> peek = activeWinSeats(entryId);
        if (pendingReservation(peek) != null) return false;
        if (peek.isEmpty()) {
            // 좌석은 이미 정리됐는데 응모만 남은 경우
            mapper.updateEntryStatus(entryId, "WON", mapper.countPaidWinSeats(entryId) > 0 ? "PAID" : "FORFEITED");
            return true;
        }
        if (!end(entry, peek, true, now)) return false;
        SaleTicketing ticketing = ticketingOf(entry);
        notifications.notifyAfterCommit(entry.memberId(), NotificationType.LOTTERY_RESULT, "당첨 결제 기한이 지났어요",
                (ticketing == null ? "" : EventLabel.prefix(ticketing.title(), ticketing.roundNo()))
                        + "결제 기한(" + Policy.LOTTERY_PAY_HOURS + "시간)이 지나 당첨이 취소되고 좌석이 반환됐어요.",
                WaitlistLinks.MY_WAITLIST);
        log.info("[L-04] 당첨 결제 기한 초과 entryId={} memberId={}", entryId, entry.memberId());
        return true;
    }

    /** [T-08] 예매 확정 훅: 당첨 좌석으로 만든 예매면 결제 완료 */
    public void afterReservationConfirmed(long reservationId) {
        List<WinSeatRow> paid = mapper.findWinSeatsByReservation(reservationId).stream()
                .filter(win -> "OFFERED".equals(win.status())).toList();
        if (paid.isEmpty()) return;
        mapper.closeWinSeats(paid.stream().map(WinSeatRow::winSeatId).toList(), "PAID");
        paid.stream().map(WinSeatRow::entryId).distinct().forEach(entryId -> {
            if (mapper.countActiveWinSeats(entryId) == 0) mapper.updateEntryStatus(entryId, "WON", "PAID");
        });
        log.info("[L-04] 당첨 좌석 결제 완료 reservationId={} seats={}", reservationId, paid.size());
    }

    /**
     * 당첨 좌석을 RETURNED로 끝내고 좌석을 반환한다. 좌석 → 당첨 좌석 순으로 잠근 뒤 다시 확인한다.
     * peek에 있던 예매는 호출 쪽이 먼저 잠그고(findReservationStatus는 FOR UPDATE) 상태를 확인했다.
     */
    private boolean end(EntryRow entry, List<WinSeatRow> peek, boolean expiredOnly, LocalDateTime now) {
        if (peek.isEmpty()) return false;
        List<Long> seatIds = peek.stream().map(WinSeatRow::seatId).sorted().toList();
        bookingMapper.lockSeatsByIds(seatIds);
        List<WinSeatRow> wins = mapper.lockActiveWinSeats(entry.entryId());
        if (wins.isEmpty()) return false;
        // peek 뒤에 purchase가 커밋돼 새 예매(PENDING)가 붙었으면 끝내지 않는다. 끝내면 그 예매가 PENDING으로 남아 좌석을 영구히 막는다.
        // 지금 그 예매를 잠그면 잠금 순서(예매 → 좌석)가 뒤집히므로 상태가 바뀐 것으로 보고, 다음 정리 때 예매부터 다시 본다
        if (!reservationIds(peek).containsAll(reservationIds(wins))) return false;
        List<Long> lockedSeats = wins.stream().map(WinSeatRow::seatId).sorted().toList();
        if (!seatIds.containsAll(lockedSeats)) return false;
        if (expiredOnly && wins.stream().anyMatch(win -> win.payDeadlineAt() != null && win.payDeadlineAt().isAfter(now))) {
            return false;
        }
        mapper.closeWinSeats(wins.stream().map(WinSeatRow::winSeatId).toList(), "RETURNED");
        mapper.updateEntryStatus(entry.entryId(), "WON",
                mapper.countPaidWinSeats(entry.entryId()) > 0 ? "PAID" : "FORFEITED");
        seatReturn.returnHeldSeats(ticketingOf(entry).eventId(), lockedSeats, entry.memberId());
        return true;
    }

    private List<WinSeatRow> activeWinSeats(long entryId) {
        return mapper.findWinSeatsByEntry(entryId).stream().filter(win -> "OFFERED".equals(win.status())).toList();
    }

    /** 당첨 좌석으로 만든 예매를 잠그고(좌석보다 먼저) 그중 아직 진행 중(PENDING)인 것 */
    private Long pendingReservation(List<WinSeatRow> wins) {
        return OfferReservationLocks.pending(OfferReservationLocks.lock(saleMapper, reservationIds(wins)));
    }

    private static Set<Long> reservationIds(List<WinSeatRow> wins) {
        return wins.stream().map(WinSeatRow::reservationId).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private SaleTicketing ticketingOf(EntryRow entry) {
        LotteryRow lottery = mapper.findById(entry.lotteryId());
        return saleMapper.findTicketingByEvent(lottery.eventId());
    }

    private EntryRow requireMine(long memberId, long entryId) {
        EntryRow entry = mapper.findEntry(entryId);
        if (entry == null || entry.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "응모를 찾을 수 없어요.");
        }
        return entry;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }
}
