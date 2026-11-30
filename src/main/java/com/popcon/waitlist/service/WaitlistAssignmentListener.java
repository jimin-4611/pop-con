package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.service.SeatReturnListener;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.GradeRow;
import com.popcon.waitlist.mapper.WaitlistMapper.NewOffer;
import com.popcon.waitlist.mapper.WaitlistMapper.OfferRow;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.Waiter;
import com.popcon.waitlist.service.WaitlistRules.SeatCandidate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * [W-03] 취소 좌석 대기열 배정 (공통 규칙 2). 좌석이 어떤 이유로든 반환되면 SeatReturnService가 AVAILABLE로 바꾸기 전에 부른다.
 * <ol>
 *   <li>그 좌석에 아직 끝나지 않은 구매권이 있으면 먼저 정리한다.
 *       구매권 시간이 남았으면(결제 실패·이전 선점 정리로 돌아온 경우) 같은 대기자에게 구매권 만료 시각까지 다시 잡아 준다.
 *       시간이 지났으면 만료(EXPIRED, W-07 제재 집계) 처리하고 다음 대기자에게 넘긴다.</li>
 *   <li>남은 좌석은 신청 순으로 원하는 등급·매수가 맞는 대기자에게 구매권(30분)을 준다.
 *       좌석은 대기자 HOLD(만료 = 구매권 만료)로 바꿔 다른 사람이 고를 수 없게 한다.</li>
 * </ol>
 * 판매 종료 뒤에는 새 구매권을 주지 않는다 (공통 규칙 7). 좌석 잠금은 호출 쪽이 이미 잡았다 (다른 좌석은 잠그지 않는다).
 * 추첨 당첨 좌석 정리(LotterySeatReturnListener, @Order 10)가 먼저 돈다.
 */
@Component
@Profile("cluster")
@Order(20)
public class WaitlistAssignmentListener implements SeatReturnListener {
    private static final Logger log = LoggerFactory.getLogger(WaitlistAssignmentListener.class);
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("HH:mm");

    private final WaitlistMapper mapper;
    private final TicketingBookingMapper bookingMapper;
    private final MemberHoldingCounter holdingCounter;
    private final OfferExpirySanction sanction;
    private final NotificationService notifications;

    public WaitlistAssignmentListener(WaitlistMapper mapper, TicketingBookingMapper bookingMapper,
                                      MemberHoldingCounter holdingCounter, OfferExpirySanction sanction,
                                      NotificationService notifications) {
        this.mapper = mapper;
        this.bookingMapper = bookingMapper;
        this.holdingCounter = holdingCounter;
        this.sanction = sanction;
        this.notifications = notifications;
    }

    @Override
    public List<Long> beforeSeatsReturned(long eventId, List<Long> seatIds) {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        // 호출 쪽이 이미 잠근 좌석이라 바로 통과한다. 가격·현재 상태를 읽는다
        Map<Long, LockedSeat> seats = bookingMapper.lockSeatsByIds(seatIds).stream()
                .collect(Collectors.toMap(LockedSeat::seatId, Function.identity()));
        List<Long> claimed = new ArrayList<>(settleActiveOffers(eventId, seatIds, seats, now));

        List<SeatCandidate> remaining = seatIds.stream().filter(id -> !claimed.contains(id) && seats.containsKey(id))
                .map(id -> new SeatCandidate(id, seats.get(id).price())).collect(Collectors.toCollection(ArrayList::new));
        if (!remaining.isEmpty()) claimed.addAll(assign(eventId, remaining, now));
        return claimed;
    }

    /** 1) 반환되는 좌석에 남아 있던 구매권 정리. 같은 대기자에게 다시 잡아 준 좌석을 돌려준다 */
    private List<Long> settleActiveOffers(long eventId, List<Long> seatIds, Map<Long, LockedSeat> seats,
                                          LocalDateTime now) {
        List<OfferRow> active = mapper.findActiveOffersBySeats(seatIds);
        if (active.isEmpty()) return List.of();
        List<Long> reclaimed = new ArrayList<>();
        Set<Long> touchedWaitlists = new HashSet<>();
        Set<Long> expiredMembers = new HashSet<>();
        for (OfferRow offer : active) {
            LockedSeat seat = seats.get(offer.seatId());
            boolean heldByWaiter = seat != null && "HOLD".equals(seat.status())
                    && Objects.equals(seat.holdMemberId(), offer.memberId());
            if (heldByWaiter && offer.expiresAt().isAfter(now)) {
                mapper.resetHoldExpiry(List.of(offer.seatId()), offer.memberId(), offer.expiresAt());
                reclaimed.add(offer.seatId());
                continue;
            }
            // 판매로 이어진 좌석이 취소되어 돌아온 경우(확정 후처리를 놓친 경우)는 구매 완료로, 나머지는 만료로 본다
            String to = seat != null && "BOOKED".equals(seat.status()) ? "PURCHASED" : "EXPIRED";
            mapper.closeOffers(List.of(offer.offerId()), to, now);
            touchedWaitlists.add(offer.waitlistId());
            if ("EXPIRED".equals(to)) expiredMembers.add(offer.memberId());
        }
        for (long waitlistId : touchedWaitlists) {
            if (mapper.countActiveOffers(waitlistId) > 0) continue;
            String to = mapper.countPurchasedOffers(waitlistId) > 0 ? "COMPLETED" : "EXPIRED";
            mapper.updateStatus(waitlistId, "OFFERED", to, now);
        }
        SaleTicketing event = expiredMembers.isEmpty() ? null : mapper.findTicketingByEvent(eventId);
        String prefix = event == null ? "" : EventLabel.prefix(event.title(), event.roundNo());
        for (long memberId : expiredMembers) {
            sanction.afterExpiry(memberId, now);
            notifications.notifyAfterCommit(memberId, NotificationType.WAITLIST_OFFER, "구매권이 만료됐어요",
                    prefix + "구매 시간(" + Policy.WAITLIST_OFFER_MINUTES + "분) 안에 결제가 끝나지 않아 좌석이 다음 대기자에게 넘어갔어요.",
                    WaitlistLinks.MY_WAITLIST);
        }
        if (!reclaimed.isEmpty()) log.info("[W-03] 구매권 좌석을 같은 대기자에게 다시 잡음 seats={}", reclaimed);
        return reclaimed;
    }

    /** 2) 신청 순으로 대기자에게 구매권 배정 */
    private List<Long> assign(long eventId, List<SeatCandidate> remaining, LocalDateTime now) {
        SaleTicketing ticketing = mapper.findTicketingByEvent(eventId);
        if (ticketing == null || !"APPROVED".equals(ticketing.eventStatus()) || !now.isBefore(ticketing.closesAt())) {
            return List.of();
        }
        List<Waiter> queue = mapper.findWaitingQueue(eventId, Policy.WAITLIST_ASSIGN_SCAN_LIMIT);
        if (queue.isEmpty()) return List.of();
        Map<Long, Set<Integer>> grades = mapper.findGrades(queue.stream().map(Waiter::waitlistId).toList()).stream()
                .collect(Collectors.groupingBy(GradeRow::waitlistId,
                        Collectors.mapping(GradeRow::price, Collectors.toSet())));

        List<Long> claimed = new ArrayList<>();
        LocalDateTime expiresAt = now.plusMinutes(Policy.WAITLIST_OFFER_MINUTES);
        for (Waiter waiter : queue) {
            if (remaining.isEmpty()) break;
            List<Long> picked = WaitlistRules.pickSeats(remaining, grades.getOrDefault(waiter.waitlistId(), Set.of()),
                    waiter.qty());
            if (picked == null) continue;
            // 신청한 뒤 다른 경로(양도 등)로 보유 매수가 늘었으면 이번에는 건너뛴다
            // TODO(확인 필요): 한도를 넘게 된 대기를 자동 취소할지
            if (holdingCounter.count(eventId, waiter.memberId()) + picked.size() > ticketing.maxPerMember()) continue;
            // 그 사이 본인이 취소했으면 0 → 다음 대기자
            if (mapper.updateStatus(waiter.waitlistId(), "WAITING", "OFFERED", now) == 0) continue;
            mapper.insertOffers(picked.stream().map(seatId -> new NewOffer(waiter.waitlistId(), eventId,
                    waiter.memberId(), seatId, expiresAt, now.getHour())).toList());
            if (mapper.holdSeatsForOffer(picked, waiter.memberId(), expiresAt) != picked.size()) {
                throw new IllegalStateException("[W-03] 구매권 좌석을 잡지 못함 seats=" + picked);
            }
            remaining.removeIf(seat -> picked.contains(seat.seatId()));
            claimed.addAll(picked);
            notifications.notifyAfterCommit(waiter.memberId(), NotificationType.WAITLIST_OFFER,
                    "취소표 구매권이 도착했어요",
                    EventLabel.withRound(ticketing.title(), ticketing.roundNo()) + " " + picked.size() + "매. " + UNTIL.format(expiresAt) + "까지 ("
                            + Policy.WAITLIST_OFFER_MINUTES + "분) 구매할 수 있어요.",
                    WaitlistLinks.MY_WAITLIST);
            log.info("[W-03] 구매권 배정 waitlistId={} memberId={} seats={} expiresAt={}", waiter.waitlistId(),
                    waiter.memberId(), picked, expiresAt);
        }
        return claimed;
    }
}
