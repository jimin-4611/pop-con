package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.SeatReturnService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.OfferRow;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [W-03][W-04][W-07] 구매권 구매·포기·만료와 예매 확정 후처리.
 * <ul>
 *   <li>구매: 구매권 좌석(이미 대기자 HOLD)으로 예매(PENDING)를 만들어 기존 결제 흐름(T-07)을 그대로 쓴다.
 *       결제가 승인되면 {@link #afterReservationConfirmed}가 구매권을 PURCHASED, 대기를 COMPLETED로 바꾼다.</li>
 *   <li>포기·만료: 구매권을 끝내고 좌석을 SeatReturnService로 반환한다. 반환 훅(WaitlistAssignmentListener)이
 *       다음 대기자에게 다시 배정하고, 맞는 대기자가 없는 좌석만 AVAILABLE이 된다 (공통 규칙 2).</li>
 * </ul>
 * 잠금 순서: 예매 → 좌석(seat_id 오름차순) → 구매권 → 대기. 대기 상태는 조건부 UPDATE로 바꾼다.
 */
@Service
@Profile("cluster")
public class WaitlistOfferService {
    private static final Logger log = LoggerFactory.getLogger(WaitlistOfferService.class);
    private static final String CHANGED = "구매권 상태가 바뀌었어요. 다시 불러와 주세요.";

    private final WaitlistMapper mapper;
    private final TicketingBookingMapper bookingMapper;
    private final SeatReturnService seatReturn;
    private final OfferExpirySanction sanction;
    private final NotificationService notifications;
    private final OfferReservationWriter reservationWriter;

    public WaitlistOfferService(WaitlistMapper mapper, TicketingBookingMapper bookingMapper,
                                SeatReturnService seatReturn, OfferExpirySanction sanction,
                                NotificationService notifications, OfferReservationWriter reservationWriter) {
        this.mapper = mapper;
        this.bookingMapper = bookingMapper;
        this.seatReturn = seatReturn;
        this.sanction = sanction;
        this.notifications = notifications;
        this.reservationWriter = reservationWriter;
    }

    /** 구매하기: 구매권 좌석 전부로 예매를 만든다. 이미 만든 예매(결제 전·중)가 있으면 그것을 돌려준다 */
    @Transactional
    public HoldResponse purchase(long memberId, long waitlistId) {
        WaitlistRow waitlist = requireMine(memberId, waitlistId);
        if (!"OFFERED".equals(waitlist.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "구매할 수 있는 구매권이 없어요.");
        }
        LocalDateTime now = now();
        List<OfferRow> peek = activeOffers(waitlistId);
        if (peek.isEmpty()) throw new BookingException(HttpStatus.CONFLICT, "구매할 수 있는 구매권이 없어요.");
        SaleTicketing ticketing = mapper.findTicketingByEvent(waitlist.eventId());

        Map<Long, String> reservations = OfferReservationLocks.lock(mapper, reservationIds(peek));
        List<Long> seatIds = peek.stream().map(OfferRow::seatId).sorted().toList();
        List<LockedSeat> seats = bookingMapper.lockSeatsByIds(seatIds);
        List<OfferRow> offers = mapper.lockActiveOffers(waitlistId);
        Long pending = OfferReservationLocks.pendingAfterSeats(mapper, reservationIds(offers), reservations, CHANGED);
        if (pending != null) return reservationWriter.response(pending, seats, ticketing, now);
        if (offers.isEmpty() || !offers.stream().map(OfferRow::seatId).sorted().toList().equals(seatIds)) {
            throw new BookingException(HttpStatus.CONFLICT, CHANGED);
        }
        if (offers.stream().anyMatch(offer -> !offer.expiresAt().isAfter(now))) {
            throw new BookingException(HttpStatus.CONFLICT, "구매권 유효 시간이 지났어요.");
        }
        long reservationId = reservationWriter.create(memberId, ticketing, seats, now);
        mapper.setOfferReservation(offers.stream().map(OfferRow::offerId).toList(), reservationId);
        log.info("[W-04] 구매권으로 예매 생성 waitlistId={} reservationId={} seats={}", waitlistId, reservationId, seatIds);
        return reservationWriter.response(reservationId, seats, ticketing, now);
    }

    /** 구매권 포기: 다음 대기자에게 넘긴다. 결제가 진행 중이면 포기할 수 없다 */
    @Transactional
    public void decline(long memberId, long waitlistId) {
        WaitlistRow waitlist = requireMine(memberId, waitlistId);
        if (!"OFFERED".equals(waitlist.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "포기할 수 있는 구매권이 없어요.");
        }
        List<OfferRow> peek = activeOffers(waitlistId);
        Long pending = pendingReservation(peek);
        if (pending != null) {
            bookingMapper.lockReservation(pending);
            if (bookingMapper.isPaymentInProgress(pending)) {
                throw new BookingException(HttpStatus.CONFLICT, "결제가 진행 중이라 포기할 수 없어요.");
            }
        }
        if (!end(waitlist, peek, "DECLINED", "CANCELLED", now())) {
            throw new BookingException(HttpStatus.CONFLICT, CHANGED);
        }
        if (pending != null && "PENDING".equals(mapper.findReservationStatus(pending))) {
            bookingMapper.updateItemStatus(pending, "PENDING", "CANCELLED");
            bookingMapper.updateReservationStatus(pending, "PENDING", "CANCELLED");
        }
        log.info("[W-04] 구매권 포기 waitlistId={} memberId={}", waitlistId, memberId);
    }

    /**
     * 만료 정리 (스케줄러). 결제를 시작한 예매(PENDING)가 있으면 선점 만료 정리(T-06)가 예매를 끝내며 좌석을 반환하고,
     * 그때 반환 훅이 구매권을 EXPIRED로 바꾼다. 그래서 여기서는 건너뛴다.
     */
    @Transactional
    public boolean expire(long waitlistId, LocalDateTime now) {
        WaitlistRow waitlist = mapper.findById(waitlistId);
        if (waitlist == null || !"OFFERED".equals(waitlist.status())) return false;
        List<OfferRow> peek = activeOffers(waitlistId);
        if (peek.isEmpty() || pendingReservation(peek) != null) return false;
        if (peek.stream().anyMatch(offer -> offer.expiresAt().isAfter(now))) return false;
        if (!end(waitlist, peek, "EXPIRED", "EXPIRED", now)) return false;
        sanction.afterExpiry(waitlist.memberId(), now);
        notifications.notifyAfterCommit(waitlist.memberId(), NotificationType.WAITLIST_OFFER, "구매권이 만료됐어요",
                eventPrefix(waitlist.eventId())
                        + "구매 시간(" + Policy.WAITLIST_OFFER_MINUTES + "분)이 지나 좌석이 다음 대기자에게 넘어갔어요.",
                WaitlistLinks.MY_WAITLIST);
        log.info("[W-07] 구매권 만료 waitlistId={} memberId={}", waitlistId, waitlist.memberId());
        return true;
    }

    /** [T-08] 예매 확정 훅. 구매권 예매면 구매 완료, 아니면 공통 규칙 5(직접 예매 시 대기 자동 취소) */
    public void afterReservationConfirmed(long reservationId, long eventId, long memberId) {
        LocalDateTime now = now();
        List<OfferRow> bought = mapper.findOffersByReservation(reservationId).stream()
                .filter(offer -> "OFFERED".equals(offer.status())).toList();
        if (!bought.isEmpty()) {
            mapper.closeOffers(bought.stream().map(OfferRow::offerId).toList(), "PURCHASED", now);
            bought.stream().map(OfferRow::waitlistId).distinct().forEach(waitlistId -> {
                if (mapper.countActiveOffers(waitlistId) == 0) mapper.updateStatus(waitlistId, "OFFERED", "COMPLETED", now);
            });
            log.info("[W-04] 구매권 결제 완료 reservationId={} offers={}", reservationId, bought.size());
            return;
        }
        int cancelled = mapper.cancelWaitingOfMember(memberId, eventId, now);
        if (cancelled > 0) {
            log.info("[W-01] 직접 예매로 대기 자동 취소 memberId={} eventId={} reservationId={}", memberId, eventId,
                    reservationId);
            notifications.notifyAfterCommit(memberId, NotificationType.WAITLIST_OFFER, "취소표 대기를 취소했어요",
                    eventPrefix(eventId) + "같은 행사를 직접 예매해서 대기 신청이 자동으로 취소됐어요.",
                    WaitlistLinks.MY_WAITLIST);
        }
    }

    /** [공통 규칙 7] 판매가 끝난 회차의 대기 마감. 남은 구매권은 만료 시각까지 그대로 둔다 */
    @Transactional
    public int closeForSaleEnd(List<WaitlistRow> rows, LocalDateTime now) {
        int closed = 0;
        Map<Long, String> prefixes = new HashMap<>();
        for (WaitlistRow row : rows) {
            if (mapper.updateStatus(row.waitlistId(), "WAITING", "CLOSED", now) == 0) continue;
            closed++;
            notifications.notifyAfterCommit(row.memberId(), NotificationType.WAITLIST_OFFER, "취소표 대기가 마감됐어요",
                    prefixes.computeIfAbsent(row.eventId(), this::eventPrefix) + "판매가 종료돼 대기 신청이 마감됐어요.",
                    WaitlistLinks.MY_WAITLIST);
        }
        return closed;
    }

    // ---- 내부 ----

    /** [P][T] 알림 본문 앞의 "행사 n회차 · " (회차 행사면 어느 회차인지) */
    private String eventPrefix(long eventId) {
        SaleTicketing ticketing = mapper.findTicketingByEvent(eventId);
        return ticketing == null ? "" : EventLabel.prefix(ticketing.title(), ticketing.roundNo());
    }

    /**
     * 구매권을 끝내고 좌석을 반환한다. 좌석 → 구매권 순으로 잠근 뒤 다시 확인한다.
     * peek에 있던 예매는 호출 쪽이 먼저 잠그고(findReservationStatus는 FOR UPDATE) 상태를 확인했다.
     * @return 끝낸 구매권이 있으면 true
     */
    private boolean end(WaitlistRow waitlist, List<OfferRow> peek, String offerStatus, String waitlistStatus,
                        LocalDateTime now) {
        if (peek.isEmpty()) return false;
        List<Long> seatIds = peek.stream().map(OfferRow::seatId).sorted().toList();
        bookingMapper.lockSeatsByIds(seatIds);
        List<OfferRow> offers = mapper.lockActiveOffers(waitlist.waitlistId());
        if (offers.isEmpty()) return false;
        // peek 뒤에 purchase가 커밋돼 새 예매(PENDING)가 붙었으면 끝내지 않는다. 끝내면 그 예매가 PENDING으로 남아 좌석을 영구히 막는다.
        // 지금 그 예매를 잠그면 잠금 순서(예매 → 좌석)가 뒤집히므로 상태가 바뀐 것으로 보고, 다음 정리 때 예매부터 다시 본다
        if (!reservationIds(peek).containsAll(reservationIds(offers))) return false;
        List<Long> lockedSeats = offers.stream().map(OfferRow::seatId).sorted().toList();
        if (!seatIds.containsAll(lockedSeats)) return false;
        if ("EXPIRED".equals(offerStatus) && offers.stream().anyMatch(offer -> offer.expiresAt().isAfter(now))) {
            return false;
        }
        mapper.closeOffers(offers.stream().map(OfferRow::offerId).toList(), offerStatus, now);
        String finalStatus = mapper.countPurchasedOffers(waitlist.waitlistId()) > 0 ? "COMPLETED" : waitlistStatus;
        mapper.updateStatus(waitlist.waitlistId(), "OFFERED", finalStatus, now);
        // 구매권이 끝난 뒤에 반환해야 반환 훅이 같은 좌석을 다음 대기자에게 새 구매권으로 줄 수 있다
        seatReturn.returnHeldSeats(waitlist.eventId(), lockedSeats, waitlist.memberId());
        return true;
    }

    private List<OfferRow> activeOffers(long waitlistId) {
        return mapper.findOffersByWaitlist(waitlistId).stream().filter(offer -> "OFFERED".equals(offer.status())).toList();
    }

    /** 구매권으로 만든 예매를 잠그고(좌석보다 먼저) 그중 아직 진행 중(PENDING)인 것 */
    private Long pendingReservation(List<OfferRow> offers) {
        return OfferReservationLocks.pending(OfferReservationLocks.lock(mapper, reservationIds(offers)));
    }

    private static Set<Long> reservationIds(List<OfferRow> offers) {
        return offers.stream().map(OfferRow::reservationId).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private WaitlistRow requireMine(long memberId, long waitlistId) {
        WaitlistRow waitlist = mapper.findById(waitlistId);
        if (waitlist == null || waitlist.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "대기 신청을 찾을 수 없어요.");
        }
        return waitlist;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }
}
