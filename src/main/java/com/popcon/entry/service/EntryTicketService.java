package com.popcon.entry.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.entry.dto.EntryInserts.NewEntryHold;
import com.popcon.entry.dto.EntryRows.Hold;
import com.popcon.entry.dto.EntryRows.SaleTarget;
import com.popcon.entry.dto.EntryRows.TicketTypeRow;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPhase;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import com.popcon.orderpayment.service.PayableOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * [P] 입장권(ENTRY) 구매: 선점 → 확정 / 포기 / 만료.
 * 수량은 AGENTS.md 4장 ② 조건부 UPDATE 한 번으로만 바꾼다 (조회 → 자바 계산 → 저장 금지).
 * 같은 회원의 동시 선점은 member 행 잠금(FOR UPDATE)으로 줄 세워 회차당 매수 제한을 지킨다.
 * 잠금 순서: member → entry_hold → entry_ticket_type (교착 방지).
 * 유료 입장권은 결제 서버(payment.order_type = ENTRY)로 결제하고, 확정(held → sold)은 결제 결과 메시지(applyPaymentResult)로 한다.
 * 무료(0원)는 결제 없이 바로 확정(confirm). 결제가 진행 중이거나 승인된 선점은 포기·만료하지 않는다.
 * 결제 서버가 없는 환경의 결제 건너뛰기(테스트)는 OrderPaymentService가 popcon.payment.allow-skip을 확인한 뒤 부른다.
 * 확정 구매는 입장 시각(회차 시작, 회차가 없으면 행사 시작일) Policy.CANCEL_DEADLINE_HOURS 시간 전까지 통째로 취소한다.
 * 취소하면 sold_qty를 돌려주고, 결제한 구매는 전액 환불 요청(payment_refund CANCEL)을 같은 트랜잭션에 남긴다.
 * TODO(확인 필요): 입장권 취소 수수료·부분 취소 규칙은 설계서에 없다 (지금은 전액 환불, 구매 단위 취소). 입장권 QR(ticket 행)은 아직 없다.
 */
@Service
public class EntryTicketService implements PayableOrder {

    private static final Logger log = LoggerFactory.getLogger(EntryTicketService.class);
    /** [P] 내 입장권 구매 목록 (내 티켓 화면) */
    static final String MY_PURCHASES_LINK = "/popspot/?tab=my-tickets";

    /**
     * PAYMENT_PENDING: 남은 수량은 0이지만 선점·구매권으로 잡힌 수량이 있어 결제 결과에 따라 다시 풀릴 수 있다.
     * 공통 규칙 3: 남은 수량도, 잡힌 수량도 0일 때만 SOLD_OUT
     */
    public enum SaleState { ON_SALE, PAYMENT_PENDING, SOLD_OUT, NOT_OPEN, CLOSED, STOPPED }

    /** holding: 결제 진행 중인 수량 (선점 + 구매권) */
    public record TicketType(long ticketTypeId, Long scheduleId, Integer roundNo, LocalDateTime scheduleStartsAt,
                             LocalDateTime scheduleEndsAt, String name, int price, int totalQty, int remaining,
                             int holding, int maxPerMember, SaleState state) {
    }

    public record EntryTickets(OffsetDateTime serverNow, List<TicketType> types) {
    }

    /**
     * confirmable: 결제 없이 바로 확정할 수 있는지 (무료 입장권의 선점).
     * cancellable: 지금 취소할 수 있는지 (확정 구매, 취소 기한 전), cancelDeadline: 취소 기한 (확정 구매가 아니면 null).
     * refundAmount: 취소하면(했으면) 돌려받는 금액 = 승인된 결제 금액 (무료·결제 없이 확정이면 0).
     * refundStatus: 환불 요청 상태 REQUESTED / DONE (없으면 null).
     * serverNow: 응답을 만든 서버 시각. 화면은 expiresAt과의 차이로 남은 시간을 센다 (공통 규칙 1)
     */
    public record HoldView(long holdId, long eventId, String eventTitle, String typeName,
                           LocalDateTime scheduleStartsAt, int qty, int unitPrice, int amount, String status,
                           OffsetDateTime expiresAt, boolean confirmable, boolean cancellable,
                           OffsetDateTime cancelDeadline, int refundAmount, String refundStatus,
                           OffsetDateTime serverNow) {
    }

    private final EntryTicketMapper mapper;
    private final EventMapper eventMapper;
    private final NotificationService notificationService;
    private final OrderPaymentLedger payments;
    private final Clock clock;
    /** AGENTS.md 8장 선점 요청 제한 (회원당 10초에 5회). 좌석 선점과 같은 Redis 카운터를 쓴다 */
    private final BookingGuardRepository guard;

    @Autowired
    public EntryTicketService(EntryTicketMapper mapper, EventMapper eventMapper,
                              NotificationService notificationService, OrderPaymentLedger payments,
                              BookingGuardRepository guard) {
        this(mapper, eventMapper, notificationService, payments, Clock.system(Policy.ZONE), guard);
    }

    EntryTicketService(EntryTicketMapper mapper, EventMapper eventMapper, NotificationService notificationService,
                       OrderPaymentLedger payments, Clock clock, BookingGuardRepository guard) {
        this.mapper = mapper;
        this.eventMapper = eventMapper;
        this.notificationService = notificationService;
        this.payments = payments;
        this.clock = clock;
        this.guard = guard;
    }

    @Override
    public OrderPaymentType type() {
        return OrderPaymentType.ENTRY;
    }

    /** 행사 상세의 권종 목록. 공개 행사가 아니면 null, 입장권 행사가 아니면 빈 목록 */
    @Transactional(readOnly = true)
    public EntryTickets listTypes(long eventId) {
        Event event = eventMapper.findById(eventId);
        if (event == null) {
            return null;
        }
        LocalDateTime now = LocalDateTime.now(clock);
        OffsetDateTime serverNow = now.atZone(Policy.ZONE).toOffsetDateTime();
        if (!"ENTRY".equals(event.getSaleType()) || !"APPROVED".equals(event.getStatus())) {
            return new EntryTickets(serverNow, List.of());
        }
        // 행사 예매 기간은 상세 조회에 없어서 권종의 판매 대상 조회로 판정한다 (권종 수만큼, 회차 단위 한 번 조회 + 행사 1건)
        List<TicketTypeRow> rows = mapper.findTypesByEvent(eventId);
        SaleTarget eventWindow = rows.isEmpty() ? null : mapper.findSaleTarget(rows.get(0).ticketTypeId());
        List<TicketType> types = rows.stream().map(row -> new TicketType(row.ticketTypeId(), row.scheduleId(),
                row.roundNo(), row.scheduleStartsAt(), row.scheduleEndsAt(), row.name(), row.price(),
                row.totalQty(), Math.max(0, row.remaining()), holding(row), row.maxPerMember(),
                state(row.status(), row.remaining(), holding(row),
                        coalesce(row.saleStartsAt(), eventWindow == null ? null : eventWindow.bookingOpensAt()),
                        closesAt(row.saleEndsAt(), eventWindow == null ? null : eventWindow.bookingClosesAt(),
                                row.scheduleStartsAt()),
                        row.scheduleStatus(), now))).toList();
        return new EntryTickets(serverNow, types);
    }

    /**
     * READ COMMITTED: 회원 행을 잠근 뒤의 보유 매수 조회가 방금 커밋된 다른 선점을 봐야 한다.
     * REPEATABLE READ면 잠금 전 첫 조회(findSaleTarget) 때 스냅샷이 정해져, 같은 회원의 동시 요청이 한도를 넘는다 (펀딩과 같은 방식)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public HoldView hold(long memberId, long ticketTypeId, int qty) {
        if (!guard.tryAcquireHoldRate(memberId, clock.millis())) {
            throw new EntryException(HttpStatus.TOO_MANY_REQUESTS,
                    "선점 요청이 너무 잦아요. " + Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        if (qty < 1 || qty > 4) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "매수는 1~4매로 골라 주세요.");
        }
        SaleTarget target = mapper.findSaleTarget(ticketTypeId);
        if (target == null || !"ENTRY".equals(target.saleType()) || !"APPROVED".equals(target.eventStatus())) {
            throw new EntryException(HttpStatus.NOT_FOUND, "판매 중인 입장권을 찾을 수 없어요.");
        }
        if (Objects.equals(target.ownerMemberId(), memberId)) {
            throw new EntryException(HttpStatus.FORBIDDEN, "내가 등록한 행사는 예매할 수 없어요.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        SaleState state = state(target.typeStatus(), Integer.MAX_VALUE,
                coalesce(target.saleStartsAt(), target.bookingOpensAt()),
                closesAt(target.saleEndsAt(), target.bookingClosesAt(), target.scheduleStartsAt()),
                target.scheduleStatus(), now);
        switch (state) {
            case NOT_OPEN -> throw new EntryException(HttpStatus.CONFLICT, "아직 판매가 시작되지 않았어요.");
            case CLOSED -> throw new EntryException(HttpStatus.CONFLICT, "판매가 끝난 회차예요.");
            case STOPPED -> throw new EntryException(HttpStatus.CONFLICT, "판매가 중지된 입장권이에요.");
            default -> { }
        }

        Boolean emailVerified = mapper.lockMemberEmailVerified(memberId);
        if (emailVerified == null) {
            throw new EntryException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        if (!emailVerified) {
            throw new EntryException(HttpStatus.FORBIDDEN, "이메일 인증을 마치면 예매할 수 있어요.");
        }
        // 공통 규칙 4: 한 회차 보유 매수(선점 + 구매 완료) + 이번 매수 ≤ 한도
        int owned = mapper.sumOwnedQty(memberId, target.eventId(), target.scheduleId(), now);
        if (owned + qty > target.maxPerMember()) {
            throw new EntryException(HttpStatus.CONFLICT, "한 회차에 " + target.maxPerMember()
                    + "매까지 예매할 수 있어요. (지금 " + owned + "매 보유)");
        }
        // AGENTS.md 4장 ②: 남은 수량 판정과 차감을 UPDATE 한 번으로
        if (mapper.increaseHeld(ticketTypeId, qty) == 0) {
            throw new EntryException(HttpStatus.CONFLICT, "남은 수량이 부족해요.");
        }
        LocalDateTime expiresAt = now.plusMinutes(Policy.ENTRY_HOLD_MINUTES).withNano(0);
        NewEntryHold hold = new NewEntryHold(ticketTypeId, memberId, qty, target.price(), expiresAt);
        mapper.insertHold(hold);
        int amount = qty * target.price();
        return new HoldView(hold.getHoldId(), target.eventId(), target.eventTitle(), target.typeName(),
                target.scheduleStartsAt(), qty, target.price(), amount, "HOLD",
                expiresAt.atZone(Policy.ZONE).toOffsetDateTime(), confirmable(amount), false, null, 0, null,
                now.atZone(Policy.ZONE).toOffsetDateTime());
    }

    /** 무료 입장권 확정. 유료는 결제(OrderPaymentController)로만 확정한다 */
    @Transactional
    public HoldView confirm(long memberId, long holdId) {
        return confirmDirect(memberId, holdId, false);
    }

    /** 결제 서버가 없는 환경의 결제 건너뛰기(테스트). 유료도 결제 없이 확정한다 */
    @Override
    @Transactional
    public void confirmWithoutPayment(long memberId, long holdId) {
        confirmDirect(memberId, holdId, true);
    }

    private HoldView confirmDirect(long memberId, long holdId, boolean paidAllowed) {
        Hold hold = requireOwnHold(memberId, holdId);
        if ("CONFIRMED".equals(hold.status())) {
            return view(hold); // 두 번 눌러도 같은 결과
        }
        if (!"HOLD".equals(hold.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "선점 시간이 지났어요. 다시 선택해 주세요.");
        }
        if (!paidAllowed && !confirmable(hold.qty() * hold.unitPrice())) {
            throw new EntryException(HttpStatus.CONFLICT, "유료 입장권은 결제한 뒤 확정돼요.");
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (mapper.confirmHold(holdId, memberId, now) == 0) {
            throw new EntryException(HttpStatus.CONFLICT, "선점 시간이 지났어요. 다시 선택해 주세요.");
        }
        if (mapper.moveHeldToSold(hold.ticketTypeId(), hold.qty()) == 0) {
            // held_qty가 이 선점만큼 없다 = 수량이 어긋남. 확정을 되돌린다
            throw new IllegalStateException("entry_ticket_type " + hold.ticketTypeId() + " held_qty 부족");
        }
        notifyConfirmed(hold);
        return view(findOwnHold(memberId, holdId));
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSnapshot findOrder(long memberId, long holdId) {
        Hold hold = findOwnHold(memberId, holdId);
        if (hold == null) return null;
        OrderPhase phase = switch (hold.status()) {
            case "HOLD" -> OrderPhase.PENDING;
            case "CONFIRMED" -> OrderPhase.PAID;
            case "EXPIRED" -> OrderPhase.EXPIRED;
            default -> OrderPhase.CANCELLED;
        };
        return new OrderSnapshot(phase, hold.status(), hold.qty() * hold.unitPrice(), hold.expiresAt());
    }

    /**
     * 결제 결과 반영. 선점 행을 잠근 뒤 판단한다.
     * 승인: HOLD면 CONFIRMED로 바꾸고 held → sold (AGENTS.md 4장 ② 조건부 UPDATE). 결제 중에는 만료하지 않으므로 만료 시각은 보지 않는다.
     * 거절: HOLD면 RELEASED(결제 실패)로 바꾸고 held_qty를 돌려준다.
     */
    @Override
    @Transactional
    public void applyPaymentResult(long holdId, boolean approved) {
        Hold hold = mapper.lockHold(holdId);
        if (hold == null) {
            log.error("[P] 결제 결과의 입장권 선점이 없음 holdId={}", holdId);
            return;
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (!approved) {
            if (mapper.releaseHold(holdId, hold.memberId(), now) == 1
                    && mapper.decreaseHeld(hold.ticketTypeId(), hold.qty()) == 0) {
                throw new IllegalStateException("entry_ticket_type " + hold.ticketTypeId() + " held_qty 부족");
            }
            return;
        }
        switch (hold.status()) {
            case "CONFIRMED" -> log.info("[P] 이미 확정된 입장권, 중복 메시지 무시 holdId={}", holdId);
            case "HOLD" -> {
                if (mapper.markHoldPaid(holdId, now) == 0 || mapper.moveHeldToSold(hold.ticketTypeId(), hold.qty()) == 0) {
                    // 선점 행을 잠근 채 HOLD를 봤으므로 여기 오면 수량이 어긋난 것. 롤백 후 재시도, 계속 실패하면 DLQ
                    throw new IllegalStateException("[P] 입장권 결제 확정 실패 holdId=" + holdId);
                }
                notifyConfirmed(hold);
            }
            default -> {
                // 결제 중에는 포기·만료하지 않으므로 여기 오면 데이터 불일치다. 돈은 돌려준다
                if (payments.requestRefund(OrderPaymentType.ENTRY, List.of(holdId), RefundReason.ORDER_VOID) > 0) {
                    log.error("[P] 승인된 결제의 입장권 선점이 {} 상태. 환불 요청 holdId={}", hold.status(), holdId);
                }
            }
        }
    }

    private void notifyConfirmed(Hold hold) {
        notificationService.notifyAfterCommit(hold.memberId(), NotificationType.BOOKING_CONFIRMED,
                "입장권 예매가 확정됐어요", hold.eventTitle() + " · " + hold.typeName() + " " + hold.qty() + "매",
                "/popspot/index.html?event=" + hold.eventId());
    }

    /**
     * 본인 포기. 이미 풀린 선점(RELEASED·EXPIRED)이면 아무것도 하지 않는다 (같은 요청을 다시 보내도 204).
     * 확정·취소된 구매는 선점이 아니므로 409 (확정 구매는 취소 API로). 결제가 진행 중이면 포기할 수 없다
     */
    @Transactional
    public void release(long memberId, long holdId) {
        Hold hold = requireOwnHold(memberId, holdId);
        Hold locked = mapper.lockHold(holdId);
        if ("CONFIRMED".equals(locked.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "구매가 확정된 입장권은 선택 취소할 수 없어요. 내 티켓에서 예매를 취소해 주세요.");
        }
        if ("CANCELLED".equals(locked.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "이미 취소한 구매예요.");
        }
        if ("HOLD".equals(locked.status()) && payments.isPaymentActive(OrderPaymentType.ENTRY, holdId)) {
            throw new EntryException(HttpStatus.CONFLICT, "결제를 처리하고 있어요. 잠시 뒤 다시 확인해 주세요.");
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (mapper.releaseHold(holdId, memberId, now) == 1 && mapper.decreaseHeld(hold.ticketTypeId(), hold.qty()) == 0) {
            throw new IllegalStateException("entry_ticket_type " + hold.ticketTypeId() + " held_qty 부족");
        }
    }

    /**
     * 확정 구매 취소 (구매 단위). 선점 행을 잠근 뒤 상태를 다시 보므로 같은 취소가 동시에 와도 한 번만 반영된다.
     * 잠금 순서 entry_hold → entry_ticket_type (선점·결제 반영과 같다).
     */
    @Transactional
    public HoldView cancel(long memberId, long holdId) {
        requireOwnHold(memberId, holdId);
        Hold hold = mapper.lockHold(holdId);
        if ("CANCELLED".equals(hold.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "이미 취소한 구매예요.");
        }
        if (!"CONFIRMED".equals(hold.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "구매가 확정된 입장권만 취소할 수 있어요.");
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (!cancellable(hold, now)) {
            throw new EntryException(HttpStatus.CONFLICT,
                    "입장 " + Policy.CANCEL_DEADLINE_HOURS + "시간 전까지만 취소할 수 있어요.");
        }
        if (mapper.cancelConfirmed(holdId, memberId, now) == 0
                || mapper.returnSold(hold.ticketTypeId(), hold.qty()) == 0) {
            // 선점 행을 잠근 채 CONFIRMED를 봤으므로 여기 오면 수량이 어긋난 것. 취소 전체를 되돌린다
            throw new IllegalStateException("[P] 입장권 취소 실패 holdId=" + holdId);
        }
        boolean refunded = hold.paidAmount() != null
                && payments.requestRefund(OrderPaymentType.ENTRY, List.of(holdId), RefundReason.CANCEL) > 0;
        notificationService.notifyAfterCommit(memberId, NotificationType.BOOKING_CANCELLED, "입장권 예매가 취소됐어요",
                hold.eventTitle() + " · " + hold.typeName() + " " + hold.qty() + "매"
                        + (refunded ? " · 결제한 " + String.format("%,d", hold.paidAmount()) + "원은 환불돼요." : ""),
                MY_PURCHASES_LINK);
        return view(mapper.findHold(holdId), now);
    }

    /** 만료 처리 한 건 (스케줄러). 결제가 진행 중이면 만료하지 않는다. @return 만료했으면 true */
    @Transactional
    public boolean expire(long holdId, long ticketTypeId, int qty) {
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        Hold hold = mapper.lockHold(holdId);
        if (hold == null || payments.isPaymentActive(OrderPaymentType.ENTRY, holdId)) {
            return false;
        }
        if (mapper.expireHold(holdId, now) == 0) {
            return false; // 그새 확정·포기됨
        }
        if (mapper.decreaseHeld(ticketTypeId, qty) == 0) {
            throw new IllegalStateException("entry_ticket_type " + ticketTypeId + " held_qty 부족");
        }
        return true;
    }

    @Transactional(readOnly = true)
    public List<HoldView> myHolds(long memberId) {
        LocalDateTime now = LocalDateTime.now(clock);
        return mapper.findMyHolds(memberId, 50).stream().map(hold -> view(hold, now)).toList();
    }

    @Transactional(readOnly = true)
    public HoldView findOwn(long memberId, long holdId) {
        return view(requireOwnHold(memberId, holdId));
    }

    private Hold requireOwnHold(long memberId, long holdId) {
        Hold hold = findOwnHold(memberId, holdId);
        if (hold == null) {
            throw new EntryException(HttpStatus.NOT_FOUND, "예매 내역을 찾을 수 없어요.");
        }
        return hold;
    }

    private Hold findOwnHold(long memberId, long holdId) {
        Hold hold = mapper.findHold(holdId);
        return hold == null || hold.memberId() != memberId ? null : hold;
    }

    private static boolean confirmable(int amount) {
        return amount == 0;
    }

    private HoldView view(Hold h) {
        return view(h, LocalDateTime.now(clock));
    }

    private HoldView view(Hold h, LocalDateTime now) {
        int amount = h.qty() * h.unitPrice();
        LocalDateTime deadline = "HOLD".equals(h.status()) ? null : cancelDeadline(h.admissionStartsAt());
        return new HoldView(h.holdId(), h.eventId(), h.eventTitle(), h.typeName(), h.scheduleStartsAt(), h.qty(),
                h.unitPrice(), amount, h.status(), h.expiresAt().atZone(Policy.ZONE).toOffsetDateTime(),
                "HOLD".equals(h.status()) && confirmable(amount), cancellable(h, now),
                deadline == null ? null : deadline.atZone(Policy.ZONE).toOffsetDateTime(),
                h.paidAmount() == null ? 0 : h.paidAmount(), h.refundStatus(),
                now.atZone(Policy.ZONE).toOffsetDateTime());
    }

    /**
     * 취소 기한: 입장 시각(회차 시작, 회차가 없으면 행사 시작일 0시)에서 좌석 예매와 같은 시간 전 (AGENTS.md 8장).
     * TODO(확인 필요): 회차가 없는 기간권은 행사 시작일을 기준으로 둔다. 설계서에 기간권 취소 기한이 정해지면 바꾼다
     */
    static LocalDateTime cancelDeadline(LocalDateTime admissionStartsAt) {
        return admissionStartsAt == null ? null : admissionStartsAt.minusHours(Policy.CANCEL_DEADLINE_HOURS);
    }

    static boolean cancellable(Hold h, LocalDateTime now) {
        LocalDateTime deadline = cancelDeadline(h.admissionStartsAt());
        return "CONFIRMED".equals(h.status()) && deadline != null && now.isBefore(deadline);
    }

    /** 판매 종료: 권종 종료 → 없으면 행사 예매 종료. 회차가 있으면 회차 시작 시각보다 늦을 수 없다 */
    static LocalDateTime closesAt(LocalDateTime typeEnds, LocalDateTime eventCloses, LocalDateTime scheduleStarts) {
        LocalDateTime closes = coalesce(typeEnds, eventCloses);
        if (scheduleStarts != null && (closes == null || scheduleStarts.isBefore(closes))) {
            return scheduleStarts;
        }
        return closes;
    }

    private static int holding(TicketTypeRow row) {
        return row.holding() == null ? 0 : Math.max(0, row.holding());
    }

    static SaleState state(String typeStatus, int remaining, LocalDateTime opens, LocalDateTime closes,
                           String scheduleStatus, LocalDateTime now) {
        return state(typeStatus, remaining, 0, opens, closes, scheduleStatus, now);
    }

    static SaleState state(String typeStatus, int remaining, int holding, LocalDateTime opens, LocalDateTime closes,
                           String scheduleStatus, LocalDateTime now) {
        if (!"ON_SALE".equals(typeStatus) || "CANCELLED".equals(scheduleStatus)) {
            return SaleState.STOPPED;
        }
        if (opens != null && now.isBefore(opens)) {
            return SaleState.NOT_OPEN;
        }
        if (closes != null && !now.isBefore(closes)) {
            return SaleState.CLOSED;
        }
        if (remaining > 0) {
            return SaleState.ON_SALE;
        }
        return holding > 0 ? SaleState.PAYMENT_PENDING : SaleState.SOLD_OUT;
    }

    private static <T> T coalesce(T a, T b) {
        return a != null ? a : b;
    }
}
