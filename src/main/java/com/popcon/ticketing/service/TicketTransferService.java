package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.TicketRow;
import com.popcon.ticketing.mapper.TicketTransferMapper;
import com.popcon.ticketing.mapper.TicketTransferMapper.NewId;
import com.popcon.ticketing.mapper.TicketTransferMapper.NewTransfer;
import com.popcon.ticketing.mapper.TicketTransferMapper.Recipient;
import com.popcon.ticketing.mapper.TicketTransferMapper.SenderItem;
import com.popcon.ticketing.mapper.TicketTransferMapper.TicketEvent;
import com.popcon.ticketing.mapper.TicketTransferMapper.TransferRow;
import com.popcon.ticketing.mapper.TicketTransferMapper.TransferView;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [T-21] 정가 지정 양도 (설계서 5장 정가 양도).
 * 등록 → 티켓 TRANSFERRING(QR 사용 불가) → 받는 사람 수락·결제 → 한 트랜잭션에서 양도인 환불 요청, 소유자 변경, 새 티켓 발급.
 * 성사되지 않으면(거절·철회·만료·결제 실패) 티켓은 양도인에게 그대로 남는다.
 * 잠금 순서: 양도 → 예매 → 좌석별 예매 상세 → 티켓.
 * [W] 대기자가 있는 회차는 대기열 양도만 가능: 등록 시 {@link TicketingSaleHook#beforeDirectTransfer}가 막는다
 *     (대기열 양도는 com.popcon.waitlist.service.WaitlistTransferService).
 */
@Service
@Profile("cluster")
public class TicketTransferService {
    private static final Logger log = LoggerFactory.getLogger(TicketTransferService.class);

    private final TicketTransferMapper mapper;
    private final TicketMapper ticketMapper;
    private final TicketingBookingMapper bookingMapper;
    private final MyReservationMapper reservationMapper;
    private final TicketIssuer ticketIssuer;
    /** [W][L] 대기자 있는 회차의 지정 양도 금지, 구매권·당첨 좌석 보유 매수 */
    private final ObjectProvider<TicketingSaleHook> saleHooks;
    /** [N-03] 양도 알림 */
    private final ActivityNotifier notifier;

    /** 공통 규칙 4: 보유 매수 (선점·그룹 예매 등 다른 곳과 같은 합계) */
    private final HoldingCountService holdingCount;

    public TicketTransferService(TicketTransferMapper mapper, TicketMapper ticketMapper,
                                 TicketingBookingMapper bookingMapper, MyReservationMapper reservationMapper,
                                 TicketIssuer ticketIssuer, ObjectProvider<TicketingSaleHook> saleHooks,
                                 ActivityNotifier notifier, HoldingCountService holdingCount) {
        this.mapper = mapper;
        this.ticketMapper = ticketMapper;
        this.bookingMapper = bookingMapper;
        this.reservationMapper = reservationMapper;
        this.ticketIssuer = ticketIssuer;
        this.saleHooks = saleHooks;
        this.notifier = notifier;
        this.holdingCount = holdingCount;
    }

    @Transactional
    public TransferView create(long senderId, long ticketId, String recipientLoginId) {
        // 입력값 오류는 티켓을 잠그기 전에 400으로 (없는 아이디의 404와 구분)
        String loginId = recipientLoginId == null ? "" : recipientLoginId.trim();
        if (loginId.isEmpty()) throw new BookingException(HttpStatus.BAD_REQUEST, "받는 분 아이디를 입력해 주세요.");
        TicketRow ticket = ticketMapper.lockTicket(ticketId);
        if (ticket == null || ticket.memberId() != senderId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓을 찾을 수 없어요.");
        }
        switch (ticket.status()) {
            case "ISSUED" -> { }
            case "TRANSFERRING" -> throw new BookingException(HttpStatus.CONFLICT, "이미 양도 진행 중인 티켓이에요.");
            case "USED" -> throw new BookingException(HttpStatus.CONFLICT, "이미 입장한 티켓이에요.");
            default -> throw new BookingException(HttpStatus.CONFLICT, "취소되었거나 양도된 티켓이에요.");
        }
        if (ticket.receivedByTransfer()) {
            throw new BookingException(HttpStatus.CONFLICT, "양도받은 티켓은 다시 양도할 수 없어요.");
        }
        TicketEvent event = mapper.findTicketEvent(ticket.eventId());
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        LocalDateTime deadline = event.showStartsAt().minusHours(Policy.TRANSFER_DEADLINE_HOURS);
        if (!now.isBefore(deadline)) {
            throw new BookingException(HttpStatus.CONFLICT, "양도 마감(공연 시작 " + Policy.TRANSFER_DEADLINE_HOURS + "시간 전)이 지났어요.");
        }
        saleHooks.orderedStream().forEach(hook -> hook.beforeDirectTransfer(ticket.eventId(), senderId));

        Recipient recipient = mapper.findRecipient(loginId);
        if (recipient == null) throw new BookingException(HttpStatus.NOT_FOUND, "받는 분 아이디를 찾을 수 없어요.");
        if (recipient.memberId() == senderId) throw new BookingException(HttpStatus.BAD_REQUEST, "자기 자신에게는 양도할 수 없어요.");
        if (!"ACTIVE".equals(recipient.status())) throw new BookingException(HttpStatus.CONFLICT, "양도받을 수 없는 계정이에요.");
        if (!recipient.emailVerified()) {
            throw new BookingException(HttpStatus.CONFLICT, "이메일 인증을 마친 회원에게만 양도할 수 있어요.");
        }
        if (event.ownerMemberId() != null && event.ownerMemberId() == recipient.memberId()) {
            throw new BookingException(HttpStatus.CONFLICT, "행사 관계자에게는 양도할 수 없어요.");
        }
        checkRecipientLimit(recipient.memberId(), event, 1);

        int price = mapper.findUnitPrice(ticket.reservationItemId());
        LocalDateTime acceptBy = now.plusHours(Policy.TRANSFER_ACCEPT_HOURS);
        var transfer = new NewTransfer(ticketId, senderId, recipient.memberId(), price,
                acceptBy.isBefore(deadline) ? acceptBy : deadline);
        ticketMapper.updateStatus(ticketId, "ISSUED", "TRANSFERRING");
        mapper.insertTransfer(transfer);
        notifier.transferRequested(recipient.memberId(), ticketId); // [N-03] 받는 사람에게 커밋 후 알림
        log.info("[T-21] 양도 등록 transferId={} ticketId={} {} → {}", transfer.transferId, ticketId, senderId,
                recipient.memberId());
        return mapper.findView(transfer.transferId);
    }

    /** 양도인 철회. 받는 사람이 결제를 시작했으면 철회할 수 없다 */
    @Transactional
    public TransferView cancel(long senderId, long transferId) {
        TransferRow transfer = lock(transferId);
        if (transfer.senderMemberId() != senderId) throw new BookingException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        if ("PAYING".equals(transfer.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "받는 분이 결제 중이라 철회할 수 없어요.");
        }
        close(transfer, "CANCELLED");
        return mapper.findView(transferId);
    }

    @Transactional
    public TransferView decline(long recipientId, long transferId) {
        TransferRow transfer = lock(transferId);
        if (transfer.recipientMemberId() != recipientId) throw new BookingException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        if ("PAYING".equals(transfer.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "결제를 시작한 양도는 거절할 수 없어요.");
        }
        close(transfer, "DECLINED");
        notifier.transferDeclined(transfer.senderMemberId(), transfer.ticketId()); // [N-03]
        return mapper.findView(transferId);
    }

    /**
     * 수락 = 결제 시작. PAYING으로 바꿔 커밋한 뒤 결제 서버를 부른다 (TransferPaymentService).
     * @return 이미 결제가 시작된 양도면 false (결제 서버를 다시 부르지 않아도 된다)
     */
    @Transactional
    public boolean prepareAccept(long recipientId, long transferId) {
        TransferRow transfer = lock(transferId);
        if (transfer.recipientMemberId() != recipientId) throw new BookingException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        if (mapper.findPaymentStatus("TRANSFER", transferId) != null) return false;
        if (!"PENDING".equals(transfer.status()) && !"PAYING".equals(transfer.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "수락할 수 없는 양도예요. (" + transfer.status() + ")");
        }
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        if (!now.isBefore(transfer.expiresAt())) throw new BookingException(HttpStatus.CONFLICT, "수락 기한이 지났어요.");
        TicketRow ticket = ticketMapper.findTicket(transfer.ticketId());
        // 이 양도는 이미 보유 매수(수락 대기)에 들어 있으므로 더하지 않는다
        checkRecipientLimit(recipientId, mapper.findTicketEvent(ticket.eventId()), 0);
        // 이미 PAYING인 양도를 다시 수락해도 수락 시각을 새로 적는다. 옛 시각이 남으면 만료 정리가 다시 연 결제를 수락 대기로 되돌린다
        mapper.updateStatus(transferId, transfer.status(), "PAYING", now);
        return true;
    }

    /** 결제 서버 호출 전에 실패하면 다시 수락 대기로 (결제 기록이 없을 때만) */
    @Transactional
    public void revertAccept(long transferId) {
        TransferRow transfer = mapper.lockTransfer(transferId);
        if (transfer != null && "PAYING".equals(transfer.status())
                && mapper.findPaymentStatus("TRANSFER", transferId) == null) {
            mapper.updateStatus(transferId, "PAYING", "PENDING", LocalDateTime.now(Policy.ZONE));
        }
    }

    /** RabbitMQ 양도 결제 결과. 같은 메시지가 다시 와도 상태를 보고 한 번만 처리한다 */
    @Transactional
    public void applyPaymentResult(PaymentResultMessage message) {
        TransferRow transfer = mapper.lockTransfer(message.orderId());
        if (transfer == null) {
            log.error("[T-21] 결제 결과의 양도가 없음 transferId={}", message.orderId());
            return;
        }
        if (!"APPROVED".equals(message.result())) {
            if ("PAYING".equals(transfer.status())) close(transfer, "FAILED");
            return;
        }
        switch (transfer.status()) {
            case "COMPLETED" -> log.info("[T-21] 이미 성사된 양도, 중복 메시지 무시 transferId={}", transfer.transferId());
            case "PAYING" -> complete(transfer);
            default -> refundRecipient(transfer, "양도가 " + transfer.status() + " 상태");
        }
    }

    /** 기한이 지난 양도 정리. Spring 여러 대가 함께 돌려도 SKIP LOCKED로 나눠 가진다 */
    @Transactional
    public boolean expire(long transferId, LocalDateTime now) {
        TransferRow transfer = mapper.lockTransferSkipLocked(transferId);
        if (transfer == null) return false;
        String payment = mapper.findPaymentStatus("TRANSFER", transferId);
        boolean expired = !now.isBefore(transfer.expiresAt());
        if ("PENDING".equals(transfer.status()) && expired) {
            close(transfer, "EXPIRED");
            return true;
        }
        if ("PAYING".equals(transfer.status())) {
            if (payment == null && !expired) {
                return mapper.revertStaleAccept(transferId, staleBefore(now)) > 0;
            }
            if (expired && (payment == null || "FAILED".equals(payment))) {
                close(transfer, payment == null ? "EXPIRED" : "FAILED");
                return true;
            }
        }
        return false;
    }

    private void complete(TransferRow transfer) {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        TicketRow peek = ticketMapper.findTicket(transfer.ticketId());
        Long senderReservationId = mapper.findItemReservationId(peek.reservationItemId());
        LockedReservation senderReservation = bookingMapper.lockReservation(senderReservationId);
        SenderItem item = mapper.lockSenderItem(peek.reservationItemId());
        TicketRow ticket = ticketMapper.lockTicket(transfer.ticketId());
        if (!"CONFIRMED".equals(item.status()) || !"TRANSFERRING".equals(ticket.status())
                || ticket.memberId() != transfer.senderMemberId()) {
            // 정상 흐름에서는 오지 않는다 (양도 중인 티켓은 취소·입장 불가). 받는 사람 결제를 돌려준다
            log.error("[T-21] 성사 직전 상태 불일치 transferId={} item={} ticket={}", transfer.transferId(),
                    item.status(), ticket.status());
            mapper.updateStatus(transfer.transferId(), "PAYING", "FAILED", now);
            if ("TRANSFERRING".equals(ticket.status())) ticketMapper.updateStatus(ticket.ticketId(), "TRANSFERRING", "ISSUED");
            refundRecipient(transfer, "상태 불일치");
            return;
        }

        // 양도인: 좌석별 예매 취소, 티켓 무효, 남은 좌석이 없으면 예매 취소
        mapper.cancelItem(item.reservationItemId());
        ticketMapper.updateStatus(ticket.ticketId(), "TRANSFERRING", "VOID");
        if (mapper.countConfirmedItems(senderReservation.reservationId()) == 0) {
            bookingMapper.updateReservationStatus(senderReservation.reservationId(), "CONFIRMED", "CANCELLED");
        }
        // 받는 사람: 확정 예매·좌석·새 티켓 (좌석은 BOOKED 그대로)
        NewId reservation = new NewId();
        mapper.insertConfirmedReservation(reservation, transfer.recipientMemberId(), senderReservation.eventId(),
                transfer.price());
        NewId newItem = new NewId();
        mapper.insertConfirmedItem(newItem, reservation.id, senderReservation.eventId(), item.layoutId(), item.seatId(),
                transfer.price());
        long newTicketId = ticketIssuer.issueTransferred(newItem.id, transfer.recipientMemberId(),
                senderReservation.eventId(), item.seatId());
        mapper.complete(transfer.transferId(), reservation.id, newTicketId, now);
        // [N-03] 양도 성사 알림 (보낸 사람·받는 사람, 커밋 후)
        notifier.transferCompleted(transfer.senderMemberId(), transfer.recipientMemberId(), senderReservation.eventId());

        // 양도인 전액 환불 (수수료 없음). PG 처리는 결제 서버가 한다
        Long senderPayment = reservationMapper.findPaymentIdForReservation(senderReservation.reservationId());
        if (senderPayment == null) {
            throw new IllegalStateException("양도인 결제가 없음 reservationId=" + senderReservation.reservationId());
        }
        reservationMapper.insertRefund(senderPayment, "TRANSFER", item.unitPrice(), 0,
                senderReservation.reservationId(), transfer.transferId());
        log.info("[T-21] 양도 성사 transferId={} newReservationId={} newTicketId={}", transfer.transferId(),
                reservation.id, newTicketId);
    }

    /** 성사되지 않은 양도에 승인된 결제를 돌려준다 (한 번만) */
    private void refundRecipient(TransferRow transfer, String why) {
        if (mapper.countRefunds(transfer.transferId(), "TRANSFER_VOID") > 0) return;
        Long paymentId = mapper.findPaymentId("TRANSFER", transfer.transferId());
        if (paymentId == null) return;
        reservationMapper.insertRefund(paymentId, "TRANSFER_VOID", transfer.price(), 0, null, transfer.transferId());
        log.warn("[T-21] 성사되지 않은 양도 결제 환불 transferId={} 사유={}", transfer.transferId(), why);
    }

    /** 양도를 끝내고 티켓을 양도인에게 돌려준다 */
    private void close(TransferRow transfer, String to) {
        if (!"PENDING".equals(transfer.status()) && !"PAYING".equals(transfer.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 끝난 양도예요. (" + transfer.status() + ")");
        }
        mapper.updateStatus(transfer.transferId(), transfer.status(), to, LocalDateTime.now(Policy.ZONE));
        ticketMapper.updateStatus(transfer.ticketId(), "TRANSFERRING", "ISSUED");
    }

    private TransferRow lock(long transferId) {
        TransferRow transfer = mapper.lockTransfer(transferId);
        if (transfer == null) throw new BookingException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        return transfer;
    }

    /**
     * 규칙 4: 받는 사람의 보유 매수 + 이번 양도. 보유 매수는 선점·그룹 예매와 같은 HoldingCountService로 센다
     * (확정 + 선점 + 수락 대기 양도 + 그룹 예매 자리 + 구매권·당첨 좌석)
     */
    void checkRecipientLimit(long recipientId, TicketEvent event, int adding) {
        bookingMapper.lockMember(recipientId);
        int owned = holdingCount.ownedSeats(recipientId, event.eventId());
        if (owned + adding > event.maxPerMember()) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "받는 분이 이 행사의 1인 한도(" + event.maxPerMember() + "매)를 넘게 돼요.");
        }
    }

    public TransferView view(long memberId, long transferId) {
        TransferView view = mapper.findView(transferId);
        if (view == null || (view.senderMemberId() != memberId && view.recipientMemberId() != memberId)) {
            throw new BookingException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        }
        return view;
    }

    public List<TransferView> incoming(long memberId) {
        return mapper.findIncoming(memberId);
    }

    public List<Long> findExpired(LocalDateTime now) {
        return mapper.findExpired(now, staleBefore(now), 50);
    }

    /** 수락만 하고 결제 서버까지 못 간 양도를 수락 대기로 되돌리는 기준: 이 시각 이전에 수락한 것 */
    private static LocalDateTime staleBefore(LocalDateTime now) {
        return now.minusMinutes(Policy.PAYMENT_LIMIT_MINUTES);
    }
}
