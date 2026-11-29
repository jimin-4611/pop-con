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
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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
 * TODO(확인 필요): PG 결제 연동 전이라 확정은 무료(0원)이거나 테스트 환경 결제 건너뛰기(popcon.payment.allow-skip)일 때만 된다.
 *                  payment.order_type에 ENTRY를 더하면(docs/schema-extension-proposal.md) 결제 서버 흐름에 붙인다.
 * TODO(확인 필요): 구매 확정 후 취소·환불, 입장권 QR(ticket 행)은 아직 없다.
 */
@Service
public class EntryTicketService {

    public enum SaleState { ON_SALE, SOLD_OUT, NOT_OPEN, CLOSED, STOPPED }

    public record TicketType(long ticketTypeId, Long scheduleId, Integer roundNo, LocalDateTime scheduleStartsAt,
                             LocalDateTime scheduleEndsAt, String name, int price, int totalQty, int remaining,
                             int maxPerMember, SaleState state) {
    }

    public record EntryTickets(OffsetDateTime serverNow, boolean paymentReady, List<TicketType> types) {
    }

    /** confirmable: 지금 결제 없이 확정할 수 있는지 (무료이거나 테스트 환경 결제 건너뛰기) */
    public record HoldView(long holdId, long eventId, String eventTitle, String typeName,
                           LocalDateTime scheduleStartsAt, int qty, int unitPrice, int amount, String status,
                           OffsetDateTime expiresAt, boolean confirmable) {
    }

    private final EntryTicketMapper mapper;
    private final EventMapper eventMapper;
    private final NotificationService notificationService;
    private final boolean paymentSkipAllowed;
    private final Clock clock;

    @Autowired
    public EntryTicketService(EntryTicketMapper mapper, EventMapper eventMapper,
                              NotificationService notificationService,
                              @Value("${popcon.payment.allow-skip:false}") boolean paymentSkipAllowed) {
        this(mapper, eventMapper, notificationService, paymentSkipAllowed, Clock.system(Policy.ZONE));
    }

    EntryTicketService(EntryTicketMapper mapper, EventMapper eventMapper, NotificationService notificationService,
                       boolean paymentSkipAllowed, Clock clock) {
        this.mapper = mapper;
        this.eventMapper = eventMapper;
        this.notificationService = notificationService;
        this.paymentSkipAllowed = paymentSkipAllowed;
        this.clock = clock;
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
            return new EntryTickets(serverNow, paymentSkipAllowed, List.of());
        }
        // 행사 예매 기간은 상세 조회에 없어서 권종의 판매 대상 조회로 판정한다 (권종 수만큼, 회차 단위 한 번 조회 + 행사 1건)
        List<TicketTypeRow> rows = mapper.findTypesByEvent(eventId);
        SaleTarget eventWindow = rows.isEmpty() ? null : mapper.findSaleTarget(rows.get(0).ticketTypeId());
        List<TicketType> types = rows.stream().map(row -> new TicketType(row.ticketTypeId(), row.scheduleId(),
                row.roundNo(), row.scheduleStartsAt(), row.scheduleEndsAt(), row.name(), row.price(),
                row.totalQty(), Math.max(0, row.remaining()), row.maxPerMember(),
                state(row.status(), row.remaining(),
                        coalesce(row.saleStartsAt(), eventWindow == null ? null : eventWindow.bookingOpensAt()),
                        closesAt(row.saleEndsAt(), eventWindow == null ? null : eventWindow.bookingClosesAt(),
                                row.scheduleStartsAt()),
                        row.scheduleStatus(), now))).toList();
        return new EntryTickets(serverNow, paymentSkipAllowed, types);
    }

    @Transactional
    public HoldView hold(long memberId, long ticketTypeId, int qty) {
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
                expiresAt.atZone(Policy.ZONE).toOffsetDateTime(), confirmable(amount));
    }

    @Transactional
    public HoldView confirm(long memberId, long holdId) {
        Hold hold = requireOwnHold(memberId, holdId);
        if ("CONFIRMED".equals(hold.status())) {
            return view(hold); // 두 번 눌러도 같은 결과
        }
        if (!"HOLD".equals(hold.status())) {
            throw new EntryException(HttpStatus.CONFLICT, "선점 시간이 지났어요. 다시 선택해 주세요.");
        }
        int amount = hold.qty() * hold.unitPrice();
        if (!confirmable(amount)) {
            throw new EntryException(HttpStatus.CONFLICT, "유료 입장권 결제는 준비 중이에요. 조금만 기다려 주세요.");
        }
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (mapper.confirmHold(holdId, memberId, now) == 0) {
            throw new EntryException(HttpStatus.CONFLICT, "선점 시간이 지났어요. 다시 선택해 주세요.");
        }
        if (mapper.moveHeldToSold(hold.ticketTypeId(), hold.qty()) == 0) {
            // held_qty가 이 선점만큼 없다 = 수량이 어긋남. 확정을 되돌린다
            throw new IllegalStateException("entry_ticket_type " + hold.ticketTypeId() + " held_qty 부족");
        }
        notificationService.notifyAfterCommit(memberId, NotificationType.BOOKING_CONFIRMED,
                "입장권 예매가 확정됐어요", hold.eventTitle() + " · " + hold.typeName() + " " + hold.qty() + "매",
                "/popspot/index.html?event=" + hold.eventId());
        return view(findOwnHold(memberId, holdId));
    }

    /** 본인 포기. 이미 끝난 선점이면 아무것도 하지 않는다 */
    @Transactional
    public void release(long memberId, long holdId) {
        Hold hold = requireOwnHold(memberId, holdId);
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
        if (mapper.releaseHold(holdId, memberId, now) == 1 && mapper.decreaseHeld(hold.ticketTypeId(), hold.qty()) == 0) {
            throw new IllegalStateException("entry_ticket_type " + hold.ticketTypeId() + " held_qty 부족");
        }
    }

    /** 만료 처리 한 건 (스케줄러). @return 만료했으면 true */
    @Transactional
    public boolean expire(long holdId, long ticketTypeId, int qty) {
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);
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
        return mapper.findMyHolds(memberId, 50).stream().map(this::view).toList();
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

    private boolean confirmable(int amount) {
        return amount == 0 || paymentSkipAllowed;
    }

    private HoldView view(Hold h) {
        int amount = h.qty() * h.unitPrice();
        return new HoldView(h.holdId(), h.eventId(), h.eventTitle(), h.typeName(), h.scheduleStartsAt(), h.qty(),
                h.unitPrice(), amount, h.status(), h.expiresAt().atZone(Policy.ZONE).toOffsetDateTime(),
                "HOLD".equals(h.status()) && confirmable(amount));
    }

    /** 판매 종료: 권종 종료 → 없으면 행사 예매 종료. 회차가 있으면 회차 시작 시각보다 늦을 수 없다 */
    static LocalDateTime closesAt(LocalDateTime typeEnds, LocalDateTime eventCloses, LocalDateTime scheduleStarts) {
        LocalDateTime closes = coalesce(typeEnds, eventCloses);
        if (scheduleStarts != null && (closes == null || scheduleStarts.isBefore(closes))) {
            return scheduleStarts;
        }
        return closes;
    }

    static SaleState state(String typeStatus, int remaining, LocalDateTime opens, LocalDateTime closes,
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
        return remaining <= 0 ? SaleState.SOLD_OUT : SaleState.ON_SALE;
    }

    private static <T> T coalesce(T a, T b) {
        return a != null ? a : b;
    }
}
