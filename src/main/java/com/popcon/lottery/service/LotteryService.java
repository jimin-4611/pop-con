package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.dto.LotteryDtos.EntryRequest;
import com.popcon.lottery.dto.LotteryDtos.LotteryInfo;
import com.popcon.lottery.dto.LotteryDtos.MyEntries;
import com.popcon.lottery.dto.LotteryDtos.MyEntry;
import com.popcon.lottery.dto.LotteryDtos.PriceTier;
import com.popcon.lottery.dto.LotteryDtos.WinSeat;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.EntryGrade;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.MyEntryRow;
import com.popcon.lottery.mapper.LotteryMapper.NewEntry;
import com.popcon.lottery.mapper.LotteryMapper.WinSeatView;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.MemberGate;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.service.MemberHoldingCounter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [L-01] 추첨 안내, [L-02] 응모·응모 취소, [L-05] 내 응모 내역.
 * 응모는 회원·추첨당 1건 (DB UNIQUE active_lottery_id, 공통 규칙 5), 1~2매, 희망 등급을 순위대로 고른다.
 * 응모 매수도 한도 - 보유 매수 이내 (공통 규칙 4). 관계자는 자기 행사에 응모할 수 없다.
 */
@Service
@Profile("cluster")
public class LotteryService {
    private static final Logger log = LoggerFactory.getLogger(LotteryService.class);
    private static final int MY_LIST_LIMIT = 50;

    private final LotteryMapper mapper;
    private final WaitlistMapper saleMapper;
    private final TicketingBookingMapper bookingMapper;
    private final MemberHoldingCounter holdingCounter;

    public LotteryService(LotteryMapper mapper, WaitlistMapper saleMapper, TicketingBookingMapper bookingMapper,
                          MemberHoldingCounter holdingCounter) {
        this.mapper = mapper;
        this.saleMapper = saleMapper;
        this.bookingMapper = bookingMapper;
        this.holdingCounter = holdingCounter;
    }

    public LotteryInfo info(long ticketingId, Long memberId) {
        SaleTicketing ticketing = visibleTicketing(ticketingId);
        LocalDateTime now = now();
        LotteryRow lottery = mapper.findByEvent(ticketing.eventId());
        if (lottery == null || "CANCELLED".equals(lottery.status())) {
            return new LotteryInfo(ticketingId, false, now, null, null, null, null, 0, null, List.of(), 0,
                    false, null, 0, null);
        }
        String phase = LotteryRules.phase(lottery.status(), lottery.entryOpensAt(), lottery.entryClosesAt(), now);
        List<PriceTier> tiers = mapper.findPriceCounts(ticketing.layoutId()).stream()
                .map(count -> new PriceTier(count.price(), count.total())).toList();
        int entries = mapper.countEntries(lottery.lotteryId());
        MyEntry mine = null;
        int myMax = 0;
        String reason;
        if (memberId == null) {
            reason = "OPEN".equals(phase) ? "로그인하면 응모할 수 있어요." : phaseReason(phase);
        } else {
            EntryRow entry = mapper.findActiveEntry(memberId, lottery.lotteryId());
            if (entry != null) mine = toView(entry, lottery, ticketing);
            myMax = Math.min(lottery.maxQty(),
                    Math.max(0, ticketing.maxPerMember() - holdingCounter.count(ticketing.eventId(), memberId)));
            reason = blockReason(ticketing, lottery, phase, memberId, entry != null, myMax);
        }
        return new LotteryInfo(ticketingId, true, now, lottery.lotteryId(), lottery.entryOpensAt(),
                lottery.entryClosesAt(), lottery.drawAt(), lottery.maxQty(), phase, tiers, entries, reason == null,
                reason, myMax, mine);
    }

    @Transactional
    public MyEntry enter(long ticketingId, long memberId, EntryRequest request) {
        SaleTicketing ticketing = visibleTicketing(ticketingId);
        LotteryRow found = mapper.findByEvent(ticketing.eventId());
        if (found == null || "CANCELLED".equals(found.status())) {
            throw new BookingException(HttpStatus.NOT_FOUND, "추첨 판매 행사가 아니에요.");
        }
        // 잠금 순서: 회원 → 추첨(공유). 추첨이 시작됐으면 끝날 때까지 기다린 뒤 아래에서 마감으로 거른다
        bookingMapper.lockMember(memberId);
        LotteryRow lottery = mapper.lockLotteryShared(found.lotteryId());
        LocalDateTime now = now();
        String phase = LotteryRules.phase(lottery.status(), lottery.entryOpensAt(), lottery.entryClosesAt(), now);

        int qty = request == null || request.qty() == null ? 0 : request.qty();
        if (qty < Policy.LOTTERY_MIN_QTY || qty > lottery.maxQty()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "응모 매수는 " + Policy.LOTTERY_MIN_QTY + "~"
                    + lottery.maxQty() + "매로 골라 주세요.");
        }
        List<Integer> prices = normalizePrices(request.prices(), ticketing.layoutId());
        int myMax = Math.min(lottery.maxQty(),
                Math.max(0, ticketing.maxPerMember() - holdingCounter.count(ticketing.eventId(), memberId)));
        boolean already = mapper.findActiveEntry(memberId, lottery.lotteryId()) != null;
        String reason = blockReason(ticketing, lottery, phase, memberId, already, myMax);
        if (reason != null) throw new BookingException(HttpStatus.CONFLICT, reason);
        if (qty > myMax) {
            throw new BookingException(HttpStatus.CONFLICT, "보유 매수를 더하면 1인 한도(" + ticketing.maxPerMember()
                    + "매)를 넘어요. 최대 " + myMax + "매까지 응모할 수 있어요.");
        }

        NewEntry entry = new NewEntry(lottery.lotteryId(), memberId, qty);
        try {
            mapper.insertEntry(entry);
        } catch (DuplicateKeyException e) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 응모했어요.");
        }
        mapper.insertEntryGrades(entry.entryId, prices);
        log.info("[L-02] 응모 entryId={} lotteryId={} memberId={} qty={} prices={}", entry.entryId,
                lottery.lotteryId(), memberId, qty, prices);
        return toView(mapper.findEntry(entry.entryId), lottery, ticketing);
    }

    /** 응모 마감 전까지만 취소할 수 있다 */
    @Transactional
    public void cancel(long memberId, long entryId) {
        EntryRow entry = mapper.findEntry(entryId);
        if (entry == null || entry.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "응모를 찾을 수 없어요.");
        }
        LotteryRow lottery = mapper.lockLotteryShared(entry.lotteryId());
        if (!"APPLIED".equals(entry.status())) throw new BookingException(HttpStatus.CONFLICT, "취소할 수 없는 응모예요.");
        if (!now().isBefore(lottery.entryClosesAt()) || "DRAWN".equals(lottery.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "응모가 마감돼 취소할 수 없어요.");
        }
        if (mapper.cancelEntry(entryId, memberId) == 0) {
            throw new BookingException(HttpStatus.CONFLICT, "취소할 수 없는 응모예요.");
        }
        log.info("[L-02] 응모 취소 entryId={} memberId={}", entryId, memberId);
    }

    public MyEntries mine(long memberId) {
        List<MyEntryRow> rows = mapper.findMine(memberId, MY_LIST_LIMIT);
        if (rows.isEmpty()) return new MyEntries(now(), List.of());
        List<Long> ids = rows.stream().map(MyEntryRow::entryId).toList();
        Map<Long, List<Integer>> grades = grades(ids);
        Map<Long, List<WinSeat>> seats = mapper.findWinSeatViews(ids).stream().collect(Collectors.groupingBy(
                WinSeatView::entryId, Collectors.mapping(LotteryService::toSeat, Collectors.toList())));
        return new MyEntries(now(), rows.stream().map(row -> new MyEntry(row.entryId(), row.lotteryId(), row.eventId(),
                row.ticketingId(), row.title(), row.venue(), row.showStartsAt(), row.qty(),
                grades.getOrDefault(row.entryId(), List.of()), row.status(), row.drawAt(), row.payDeadlineAt(),
                row.createdAt(), seats.getOrDefault(row.entryId(), List.of()), row.roundNo())).toList());
    }

    // ---- 내부 ----

    private String blockReason(SaleTicketing ticketing, LotteryRow lottery, String phase, long memberId,
                               boolean already, int myMax) {
        if (!"APPROVED".equals(ticketing.eventStatus())) return "판매가 종료됐어요.";
        if (!"OPEN".equals(phase)) return phaseReason(phase);
        if (ticketing.ownerMemberId() != null && ticketing.ownerMemberId() == memberId) {
            return "자기 행사에는 응모할 수 없어요.";
        }
        MemberGate gate = saleMapper.findMemberGate(memberId);
        if (gate == null || !"ACTIVE".equals(gate.status())) return "이용이 제한된 계정이에요.";
        if (!gate.emailVerified()) return "이메일 인증을 마친 회원만 응모할 수 있어요.";
        if (already) return "이미 응모했어요.";
        if (myMax <= 0) return "이미 1인 한도(" + ticketing.maxPerMember() + "매)만큼 가지고 있어요.";
        return null;
    }

    private static String phaseReason(String phase) {
        return switch (phase) {
            case "READY" -> "아직 응모 기간이 아니에요.";
            case "OPEN" -> null;
            case "CLOSED" -> "응모가 마감됐어요. 추첨을 기다려 주세요.";
            default -> "추첨이 끝났어요.";
        };
    }

    private List<Integer> normalizePrices(List<Integer> requested, long layoutId) {
        if (requested == null || requested.isEmpty()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "희망 등급을 하나 이상 골라 주세요.");
        }
        Set<Integer> known = mapper.findPriceCounts(layoutId).stream().map(count -> count.price())
                .collect(Collectors.toSet());
        if (requested.stream().anyMatch(price -> price == null || !known.contains(price))) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "이 행사에 없는 등급이 있어요.");
        }
        List<Integer> prices = requested.stream().distinct().toList();
        if (prices.size() != requested.size()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "같은 등급을 두 번 고를 수 없어요.");
        }
        return prices;
    }

    private Map<Long, List<Integer>> grades(List<Long> entryIds) {
        return mapper.findEntryGrades(entryIds).stream().collect(Collectors.groupingBy(EntryGrade::entryId,
                Collectors.mapping(EntryGrade::price, Collectors.toList())));
    }

    private MyEntry toView(EntryRow entry, LotteryRow lottery, SaleTicketing ticketing) {
        List<Integer> prices = grades(List.of(entry.entryId())).getOrDefault(entry.entryId(), List.of());
        List<WinSeat> seats = mapper.findWinSeatViews(List.of(entry.entryId())).stream()
                .map(LotteryService::toSeat).toList();
        return new MyEntry(entry.entryId(), lottery.lotteryId(), lottery.eventId(), ticketing.ticketingId(),
                ticketing.title(), null, ticketing.showStartsAt(), entry.qty(), prices, entry.status(),
                lottery.drawAt(), entry.payDeadlineAt(), entry.createdAt(), seats, ticketing.roundNo());
    }

    private static WinSeat toSeat(WinSeatView view) {
        return new WinSeat(view.winSeatId(), view.seatId(), view.seatName(), view.price(), view.status(),
                view.reservationId());
    }

    private SaleTicketing visibleTicketing(long ticketingId) {
        SaleTicketing ticketing = saleMapper.findTicketing(ticketingId);
        if (ticketing == null || !("APPROVED".equals(ticketing.eventStatus()) || "ENDED".equals(ticketing.eventStatus()))) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        }
        return ticketing;
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }
}
