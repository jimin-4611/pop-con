package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.dto.WaitlistDtos.JoinRequest;
import com.popcon.waitlist.dto.WaitlistDtos.MyWaitlist;
import com.popcon.waitlist.dto.WaitlistDtos.MyWaitlists;
import com.popcon.waitlist.dto.WaitlistDtos.Offer;
import com.popcon.waitlist.dto.WaitlistDtos.Tier;
import com.popcon.waitlist.dto.WaitlistDtos.WaitlistStatus;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.GradeRow;
import com.popcon.waitlist.mapper.WaitlistMapper.MemberGate;
import com.popcon.waitlist.mapper.WaitlistMapper.MyWaitlistRow;
import com.popcon.waitlist.mapper.WaitlistMapper.NewWaitlist;
import com.popcon.waitlist.mapper.WaitlistMapper.OfferView;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [W-01] 취소표 대기 신청·조회·취소. 대기열(waitlist)은 매진 회차의 취소표를 기다리는 줄이다 (대기실 waitingRoom과 다르다).
 * <ul>
 *   <li>공통 규칙 3: 신청하려는 등급이 모두 매진(AVAILABLE 0, HOLD 0)일 때만 받는다. 선점 중이면 "결제 진행 중 n석"</li>
 *   <li>공통 규칙 4: 신청 매수 ≤ 한도 - 보유 매수</li>
 *   <li>공통 규칙 5: 회원·회차당 진행 중 대기 1건 (DB UNIQUE active_event_id)</li>
 *   <li>공통 규칙 7: 판매 종료 뒤에는 신청 불가, 남은 대기는 CLOSED (WaitlistScheduler)</li>
 *   <li>관계자는 자기 행사에 대기 신청할 수 없다. 정지 계정·이메일 미인증·만료 제재(W-07) 중에는 신청 불가</li>
 * </ul>
 */
@Service
@Profile("cluster")
public class WaitlistService {
    private static final Logger log = LoggerFactory.getLogger(WaitlistService.class);
    private static final DateTimeFormatter BAN_UNTIL = DateTimeFormatter.ofPattern("M월 d일 HH:mm");
    private static final int MY_LIST_LIMIT = 50;

    private final WaitlistMapper mapper;
    private final TicketingBookingMapper bookingMapper;
    private final MemberHoldingCounter holdingCounter;

    public WaitlistService(WaitlistMapper mapper, TicketingBookingMapper bookingMapper,
                           MemberHoldingCounter holdingCounter) {
        this.mapper = mapper;
        this.bookingMapper = bookingMapper;
        this.holdingCounter = holdingCounter;
    }

    /** 티켓팅 상세의 대기 신청 영역. 비회원(memberId null)도 등급별 상태는 본다 */
    public WaitlistStatus status(long ticketingId, Long memberId) {
        SaleTicketing ticketing = mapper.findTicketing(ticketingId);
        if (ticketing == null || !visible(ticketing)) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        }
        LocalDateTime now = now();
        List<Tier> tiers = tiers(ticketing);
        int waiting = mapper.countWaiting(ticketing.eventId());
        if (memberId == null) {
            String reason = saleBlockReason(ticketing, now);
            return new WaitlistStatus(ticketingId, now, tiers, waiting, false,
                    reason != null ? reason : "로그인하면 대기 신청할 수 있어요.", 0, null);
        }
        WaitlistRow active = mapper.findActive(memberId, ticketing.eventId());
        MyWaitlist mine = active == null ? null : toView(active, ticketing);
        int maxQty = Math.max(0, ticketing.maxPerMember() - holdingCounter.count(ticketing.eventId(), memberId));
        // 화면은 매진된 등급 중에서 고르게 하므로, 매진 등급이 하나라도 있으면 그 등급들로 판단한다
        List<Tier> soldOut = tiers.stream().filter(Tier::soldOut).toList();
        String reason = blockReason(ticketing, memberId, now, soldOut.isEmpty() ? tiers : soldOut, active != null, maxQty);
        return new WaitlistStatus(ticketingId, now, tiers, waiting, reason == null, reason, maxQty, mine);
    }

    @Transactional
    public MyWaitlist join(long ticketingId, long memberId, JoinRequest request) {
        SaleTicketing ticketing = mapper.findTicketing(ticketingId);
        if (ticketing == null || !visible(ticketing)) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        }
        LocalDateTime now = now();
        // 같은 회원의 동시 신청·선점과 줄 세워 보유 매수 계산이 어긋나지 않게 한다 (잠금 순서: 회원 → 대기)
        bookingMapper.lockMember(memberId);

        List<Tier> tiers = tiers(ticketing);
        List<Integer> prices = normalizePrices(request == null ? null : request.prices(), tiers);
        int qty = request == null || request.qty() == null ? 0 : request.qty();
        if (qty < 1 || qty > ticketing.maxPerMember()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "대기 매수는 1~" + ticketing.maxPerMember() + "매로 골라 주세요.");
        }
        int maxQty = Math.max(0, ticketing.maxPerMember() - holdingCounter.count(ticketing.eventId(), memberId));
        boolean already = mapper.findActive(memberId, ticketing.eventId()) != null;
        Set<Integer> chosen = Set.copyOf(prices);
        List<Tier> targets = chosen.isEmpty() ? tiers : tiers.stream().filter(t -> chosen.contains(t.price())).toList();
        String reason = blockReason(ticketing, memberId, now, targets, already, maxQty);
        if (reason != null) throw new BookingException(HttpStatus.CONFLICT, reason);
        if (qty > maxQty) {
            throw new BookingException(HttpStatus.CONFLICT, "이 행사는 1인 " + ticketing.maxPerMember()
                    + "매까지예요. 지금은 최대 " + maxQty + "매까지 대기 신청할 수 있어요.");
        }

        NewWaitlist waitlist = new NewWaitlist(ticketing.eventId(), memberId, qty);
        try {
            mapper.insertWaitlist(waitlist);
        } catch (DuplicateKeyException e) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 이 행사에 대기 신청했어요.");
        }
        if (!prices.isEmpty()) mapper.insertGrades(waitlist.waitlistId, prices);
        log.info("[W-01] 대기 신청 waitlistId={} eventId={} memberId={} qty={} prices={}", waitlist.waitlistId,
                ticketing.eventId(), memberId, qty, prices);
        return toView(mapper.findById(waitlist.waitlistId), ticketing);
    }

    /** 본인 취소. 구매권을 받은 대기는 구매권 포기(WaitlistOfferService.decline)로 끝낸다 */
    @Transactional
    public void cancel(long memberId, long waitlistId) {
        WaitlistRow row = mapper.findById(waitlistId);
        if (row == null || row.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "대기 신청을 찾을 수 없어요.");
        }
        if ("OFFERED".equals(row.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "구매권을 받은 대기예요. 구매하거나 '구매권 포기'를 눌러 주세요.");
        }
        if (mapper.cancelWaiting(waitlistId, memberId, now()) == 0) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 끝난 대기예요.");
        }
        log.info("[W-01] 대기 취소 waitlistId={} memberId={}", waitlistId, memberId);
    }

    public MyWaitlists mine(long memberId) {
        List<MyWaitlistRow> rows = mapper.findMine(memberId, MY_LIST_LIMIT);
        if (rows.isEmpty()) return new MyWaitlists(now(), List.of());
        List<Long> ids = rows.stream().map(MyWaitlistRow::waitlistId).toList();
        Map<Long, List<Integer>> grades = mapper.findGrades(ids).stream().collect(Collectors.groupingBy(
                GradeRow::waitlistId, Collectors.mapping(GradeRow::price, Collectors.toList())));
        Map<Long, List<Offer>> offers = mapper.findOfferViews(ids).stream().collect(Collectors.groupingBy(
                OfferView::waitlistId, Collectors.mapping(WaitlistService::toOffer, Collectors.toList())));
        List<MyWaitlist> list = rows.stream().map(row -> new MyWaitlist(row.waitlistId(), row.eventId(),
                row.ticketingId(), row.title(), row.venue(), row.showStartsAt(), row.qty(),
                grades.getOrDefault(row.waitlistId(), List.of()), row.status(),
                "WAITING".equals(row.status()) ? mapper.countAhead(row.eventId(), row.waitlistId()) + 1 : null,
                row.createdAt(), row.closedAt(), offers.getOrDefault(row.waitlistId(), List.of()),
                row.roundNo())).toList();
        return new MyWaitlists(now(), list);
    }

    // ---- 내부 ----

    /**
     * 신청할 수 없는 이유 (없으면 null). targets는 신청하려는 등급 (신청 시 등급을 고르지 않았으면 모든 등급).
     * 순서: 판매 기간 → 추첨 → 본인 행사 → 계정 → 제재 → 이미 신청 → 매진 → 매수
     */
    private String blockReason(SaleTicketing ticketing, long memberId, LocalDateTime now, List<Tier> targets,
                               boolean already, int maxQty) {
        String sale = saleBlockReason(ticketing, now);
        if (sale != null) return sale;
        if (ticketing.ownerMemberId() != null && ticketing.ownerMemberId() == memberId) {
            return "자기 행사에는 대기 신청할 수 없어요.";
        }
        MemberGate gate = mapper.findMemberGate(memberId);
        if (gate == null || !"ACTIVE".equals(gate.status())) return "이용이 제한된 계정이에요.";
        if (!gate.emailVerified()) return "이메일 인증을 마친 회원만 대기 신청할 수 있어요.";
        if (gate.waitlistBannedUntil() != null && gate.waitlistBannedUntil().isAfter(now)) {
            return "구매권을 여러 번 놓쳐 " + BAN_UNTIL.format(gate.waitlistBannedUntil()) + "까지 대기 신청이 제한돼요.";
        }
        if (already) return "이미 이 행사에 대기 신청했어요.";
        String soldOut = WaitlistRules.soldOutBlockReason(targets);
        if (soldOut != null) return soldOut;
        if (maxQty <= 0) return "이미 1인 한도(" + ticketing.maxPerMember() + "매)만큼 가지고 있어요.";
        return null;
    }

    /** 판매 기간·추첨 여부로만 판단하는 이유 (비회원에게도 보여 준다) */
    private String saleBlockReason(SaleTicketing ticketing, LocalDateTime now) {
        if (!"APPROVED".equals(ticketing.eventStatus())) return "판매가 종료됐어요.";
        if (now.isBefore(ticketing.opensAt())) return "아직 예매 오픈 전이에요.";
        if (!now.isBefore(ticketing.closesAt())) return "판매가 종료돼 대기 신청을 받지 않아요.";
        String lottery = mapper.findLotteryStatus(ticketing.eventId());
        // 공통 규칙 6과 같은 맥락: 추첨 회차는 추첨이 끝난 뒤(당첨 결제를 놓친 좌석)부터 대기를 받는다
        // TODO(확인 필요): 추첨 회차의 대기열 사용 여부
        if (lottery != null && !"CANCELLED".equals(lottery) && !"DRAWN".equals(lottery) && !"COMPLETED".equals(lottery)) {
            return "추첨 판매 행사예요. 추첨이 끝난 뒤에 대기 신청할 수 있어요.";
        }
        return null;
    }

    private List<Integer> normalizePrices(List<Integer> requested, List<Tier> tiers) {
        if (requested == null || requested.isEmpty()) return List.of();
        Set<Integer> known = tiers.stream().map(Tier::price).collect(Collectors.toSet());
        // null은 정렬에서 NPE가 나므로 정렬 전에 거른다
        if (requested.stream().anyMatch(price -> price == null || !known.contains(price))) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "이 행사에 없는 등급이 있어요.");
        }
        return requested.stream().distinct().sorted(Comparator.reverseOrder()).toList();
    }

    private List<Tier> tiers(SaleTicketing ticketing) {
        return mapper.findTierCounts(ticketing.layoutId()).stream().map(WaitlistRules::tier).toList();
    }

    private MyWaitlist toView(WaitlistRow row, SaleTicketing ticketing) {
        List<Integer> prices = mapper.findGrades(List.of(row.waitlistId())).stream().map(GradeRow::price).toList();
        List<Offer> offers = mapper.findOfferViews(List.of(row.waitlistId())).stream()
                .map(WaitlistService::toOffer).toList();
        Integer rank = "WAITING".equals(row.status()) ? mapper.countAhead(row.eventId(), row.waitlistId()) + 1 : null;
        return new MyWaitlist(row.waitlistId(), row.eventId(), ticketing.ticketingId(), ticketing.title(), null,
                ticketing.showStartsAt(), row.qty(), prices, row.status(), rank, row.createdAt(), null, offers,
                ticketing.roundNo());
    }

    private static Offer toOffer(OfferView view) {
        return new Offer(view.offerId(), view.seatId(), view.seatName(), view.price(), view.status(),
                view.expiresAt(), view.reservationId());
    }

    private static boolean visible(SaleTicketing ticketing) {
        return "APPROVED".equals(ticketing.eventStatus()) || "ENDED".equals(ticketing.eventStatus());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }
}
