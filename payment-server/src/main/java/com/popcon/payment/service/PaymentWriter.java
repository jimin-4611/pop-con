package com.popcon.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.mapper.OutboxMapper;
import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.HeldOrderRow;
import com.popcon.payment.mapper.PaymentMapper.OrderRow;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.mapper.PaymentMapper.TransferRow;
import com.popcon.payment.mapper.RefundMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/** [T-07][T-21][F][B-04][P] 결제 기록 트랜잭션. PG 호출(네트워크)은 트랜잭션 밖에서 한다 */
@Service
@Profile("payment")
public class PaymentWriter {
    private static final Logger log = LoggerFactory.getLogger(PaymentWriter.class);
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter KEY_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final PaymentMapper paymentMapper;
    private final OutboxMapper outboxMapper;
    private final RefundMapper refundMapper;
    private final ObjectMapper objectMapper;

    public PaymentWriter(PaymentMapper paymentMapper, OutboxMapper outboxMapper, RefundMapper refundMapper,
                         ObjectMapper objectMapper) {
        this.paymentMapper = paymentMapper;
        this.outboxMapper = outboxMapper;
        this.refundMapper = refundMapper;
        this.objectMapper = objectMapper;
    }

    /** 결제할 수 있는 주문. amount는 서버가 다시 계산한 금액 */
    public record Order(OrderType orderType, long orderId, long memberId, int amount, String orderKey) {}

    /** existing: 이미 결제 기록이 있으면 그 기록 (결제를 새로 시작하지 않는다) */
    public record Prepared(Order order, PaymentRow existing) {}

    public record Begin(boolean started, PaymentRow payment) {}

    /** 결제창을 열기 전에 주문을 확인하고 PG 주문 키와 금액을 정한다. 결제 기록은 만들지 않는다 */
    @Transactional
    public Prepared prepare(OrderType orderType, long orderId, long memberId) {
        return switch (orderType) {
            case RESERVATION -> prepareReservation(orderId, memberId);
            case TRANSFER -> prepareTransfer(orderId, memberId);
            case FUNDING, STAY, ENTRY -> prepareHeldOrder(orderType, orderId, memberId);
        };
    }

    /**
     * 승인 직전에 주문을 다시 확인하고 REQUESTED 기록을 먼저 커밋한다 (PG 호출 전에 주문 키를 남겨 두는 것).
     * 이미 결제 기록이 있으면 새로 시작하지 않는다 → 결제 버튼 연타에도 PG 승인은 한 번만 시작된다.
     * 화면이 결제창에 넘긴 주문 키·금액이 서버 값과 다르면 승인하지 않는다.
     */
    @Transactional
    public Begin begin(OrderType orderType, long orderId, long memberId, String paymentKey, String orderKey, Integer amount) {
        Prepared prepared = prepare(orderType, orderId, memberId);
        if (prepared.existing() != null) return new Begin(false, prepared.existing());
        Order order = prepared.order();
        if ((orderKey != null && !orderKey.equals(order.orderKey())) || (amount != null && amount != order.amount())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제 정보가 주문과 맞지 않아요. 다시 결제해 주세요.");
        }
        paymentMapper.insertPayment(orderType.name(), orderId, memberId, order.amount(), paymentKey);
        return new Begin(true, paymentMapper.findPayment(orderType.name(), orderId));
    }

    /** [T-07] 예매 결제. 본인 주문이고, 결제 전이고, 선점이 살아 있고, 금액이 예매 상세 합계와 같아야 한다 */
    private Prepared prepareReservation(long orderId, long memberId) {
        OrderRow order = paymentMapper.lockOrder(orderId);
        if (order == null || order.memberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요.");
        }
        Order prepared = new Order(OrderType.RESERVATION, orderId, memberId, order.totalAmount(),
                orderKey(OrderType.RESERVATION, orderId, order.createdAt()));
        PaymentRow existing = paymentMapper.findPayment(OrderType.RESERVATION.name(), orderId);
        if (existing != null) return new Prepared(prepared, existing);
        if (!"PENDING".equals(order.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 주문이에요. (" + order.status() + ")");
        }
        int items = paymentMapper.countPendingItems(orderId);
        if (items == 0 || paymentMapper.countValidHolds(orderId, memberId, LocalDateTime.now(ZONE)) != items) {
            throw new PaymentException(HttpStatus.CONFLICT, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");
        }
        if (paymentMapper.sumPendingItemAmount(orderId) != order.totalAmount()) {
            throw new PaymentException(HttpStatus.CONFLICT, "주문 금액이 맞지 않아요.");
        }
        return new Prepared(prepared, null);
    }

    /** [T-21] 양도 결제. 메인 앱이 수락(PAYING)으로 바꾼 양도만, 받는 사람 본인이, 기한 안에, 정가로 결제한다 */
    private Prepared prepareTransfer(long transferId, long memberId) {
        TransferRow transfer = paymentMapper.lockTransfer(transferId);
        if (transfer == null || transfer.recipientMemberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        }
        Order prepared = new Order(OrderType.TRANSFER, transferId, memberId, transfer.price(),
                orderKey(OrderType.TRANSFER, transferId, transfer.createdAt()));
        PaymentRow existing = paymentMapper.findPayment(OrderType.TRANSFER.name(), transferId);
        if (existing != null) return new Prepared(prepared, existing);
        if (!"PAYING".equals(transfer.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 양도예요. (" + transfer.status() + ")");
        }
        if (!transfer.expiresAt().isAfter(LocalDateTime.now(ZONE))) {
            throw new PaymentException(HttpStatus.CONFLICT, "양도 수락 기한이 지났어요.");
        }
        return new Prepared(prepared, null);
    }

    /**
     * [F][B-04][P] 펀딩 후원·숙소 예약·입장권 선점 결제. 메인 앱이 수량을 잡아 둔 주문만, 본인이, 결제 기한 안에,
     * 주문에 저장된 금액(서버가 계산한 값)으로 결제한다. 펀딩은 모집 중일 때만.
     * 주문 행만 잠근다 (메인 앱 잠금 순서의 앞쪽 테이블은 잠그지 않아 교착이 생기지 않는다).
     */
    private Prepared prepareHeldOrder(OrderType type, long orderId, long memberId) {
        LocalDateTime now = LocalDateTime.now(ZONE);
        HeldOrderRow order = switch (type) {
            case FUNDING -> paymentMapper.lockFundingPledge(orderId, now);
            case STAY -> paymentMapper.lockStayReservation(orderId);
            case ENTRY -> paymentMapper.lockEntryHold(orderId);
            default -> throw new IllegalArgumentException(type.name());
        };
        if (order == null || order.memberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요.");
        }
        Order prepared = new Order(type, orderId, memberId, order.amount(), orderKey(type, orderId, order.createdAt()));
        PaymentRow existing = paymentMapper.findPayment(type.name(), orderId);
        if (existing != null) return new Prepared(prepared, existing);
        if (!order.pending()) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 주문이에요. (" + order.status() + ")");
        }
        if (order.expiresAt() == null || !order.expiresAt().isAfter(now)) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제 시간이 지났어요. 다시 주문해 주세요.");
        }
        if (!order.saleOpen()) {
            throw new PaymentException(HttpStatus.CONFLICT, "모집이 끝나 결제할 수 없어요.");
        }
        if (order.recomputedAmount() != order.amount()) {
            throw new PaymentException(HttpStatus.CONFLICT, "주문 금액이 맞지 않아요.");
        }
        return new Prepared(prepared, null);
    }

    /**
     * 승인·거절 결과와 발행할 메시지(아웃박스)를 같은 트랜잭션에 저장한다. 이미 확정된 결과면 아무것도 안 한다.
     * 단, 실패로 닫은 결제가 PG에서 승인됐으면 전액 환불을 남긴다 (refundLateApproval)
     */
    @Transactional
    public boolean complete(PaymentRow payment, boolean approved, String pgTid, String failReason) {
        String status = approved ? "APPROVED" : "FAILED";
        String reason = failReason == null ? null : failReason.substring(0, Math.min(failReason.length(), 200));
        if (paymentMapper.completePayment(payment.paymentId(), status, pgTid, reason) == 0) {
            if (approved) refundLateApproval(payment, pgTid);
            return false;
        }
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", payment.orderType());
        message.put("orderId", payment.orderId());
        message.put("memberId", payment.memberId());
        message.put("result", status);
        message.put("amount", payment.amount());
        message.put("pgTid", pgTid);
        outboxMapper.insertOutbox(payment.orderId(), OrderType.valueOf(payment.orderType()).eventType(), toJson(message));
        return true;
    }

    /**
     * 실패로 이미 닫은 결제에 PG 승인이 늦게 온 경우 (승인 응답이 재확인의 실패 처리보다 늦게 온 경우 등).
     * 메인 앱은 실패 메시지를 받고 좌석을 반환했으므로 주문을 살리지 않고, 결제 금액 전액을 ORDER_VOID로 환불 요청한다
     * (RefundProcessor가 PG 취소). 결제 행을 잠가 같은 결제의 늦은 승인이 동시에 와도 환불 요청은 한 건만 남긴다.
     */
    private void refundLateApproval(PaymentRow payment, String pgTid) {
        if (!"FAILED".equals(paymentMapper.lockPaymentStatus(payment.paymentId()))) return;
        log.error("[T-07] 실패로 닫은 결제가 PG에서 승인됨, 전액 환불 요청 paymentId={} order={} amount={}",
                payment.paymentId(), orderKey(payment), payment.amount());
        String tid = pgTid != null ? pgTid : payment.pgTid();
        if (tid == null) {
            // PG 거래 ID가 없는 환불은 RefundProcessor가 PG 취소 없이 끝내 버리므로 환불 요청을 남기지 않는다
            // TODO(확인 필요): 거래 ID 없이 승인된 경우의 처리 방법 (토스·모의 PG 승인은 늘 거래 ID를 준다)
            log.error("[T-07] PG 거래 ID가 없어 환불 요청을 남기지 못함, 관리자 확인 필요 paymentId={}", payment.paymentId());
            return;
        }
        paymentMapper.recordLateApprovalTid(payment.paymentId(), tid);
        if (refundMapper.insertVoidRefund(payment.paymentId()) == 0) {
            log.warn("[T-07] 이미 환불 요청이 있는 결제 paymentId={}", payment.paymentId());
        }
    }

    @Transactional
    public void markUnknown(long paymentId) {
        paymentMapper.markUnknown(paymentId);
    }

    /**
     * PG 주문 키 (토스 orderId: 6~64자, 영문·숫자·-_=). 종류 + 주문 ID + 주문 생성 시각.
     * 개발 DB를 다시 만들어 주문 ID가 되풀이돼도 같은 PG 키로 이전 테스트 결제와 겹치지 않게 생성 시각을 붙인다.
     */
    public static String orderKey(OrderType orderType, long orderId, LocalDateTime orderCreatedAt) {
        return "popcon-" + orderType.keyPrefix() + orderId + "-" + KEY_TIME.format(orderCreatedAt);
    }

    public static String orderKey(PaymentRow payment) {
        return orderKey(OrderType.valueOf(payment.orderType()), payment.orderId(), payment.orderCreatedAt());
    }

    private String toJson(Map<String, Object> message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
