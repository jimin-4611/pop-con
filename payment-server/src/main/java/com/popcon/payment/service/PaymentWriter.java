package com.popcon.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.payment.mapper.OutboxMapper;
import com.popcon.payment.mapper.PaymentMapper;
import com.popcon.payment.mapper.PaymentMapper.OrderRow;
import com.popcon.payment.mapper.PaymentMapper.PaymentRow;
import com.popcon.payment.mapper.PaymentMapper.TransferRow;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/** [T-07][T-21] 결제 기록 트랜잭션. PG 호출(네트워크)은 트랜잭션 밖에서 한다 */
@Service
@Profile("payment")
public class PaymentWriter {
    static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    public static final String RESERVATION = "RESERVATION";
    public static final String TRANSFER = "TRANSFER";

    private final PaymentMapper paymentMapper;
    private final OutboxMapper outboxMapper;
    private final ObjectMapper objectMapper;

    public PaymentWriter(PaymentMapper paymentMapper, OutboxMapper outboxMapper, ObjectMapper objectMapper) {
        this.paymentMapper = paymentMapper;
        this.outboxMapper = outboxMapper;
        this.objectMapper = objectMapper;
    }

    public record Begin(boolean started, PaymentRow payment) {}

    /**
     * [T-07] 예매 결제. 주문과 금액을 확인하고 REQUESTED 기록을 먼저 커밋한다 (PG 호출 전에 주문 ID를 남겨 두는 것).
     * 이미 결제 기록이 있으면 새로 시작하지 않는다 → 결제 버튼 연타에도 PG 승인은 한 번만 시작된다.
     */
    @Transactional
    public Begin beginReservation(long orderId, long memberId) {
        OrderRow order = paymentMapper.lockOrder(orderId);
        if (order == null || order.memberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요.");
        }
        PaymentRow existing = paymentMapper.findPayment(RESERVATION, orderId);
        if (existing != null) return new Begin(false, existing);
        if (!"PENDING".equals(order.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 주문이에요. (" + order.status() + ")");
        }
        int items = paymentMapper.countPendingItems(orderId);
        if (items == 0 || paymentMapper.countValidHolds(orderId, memberId, LocalDateTime.now(ZONE)) != items) {
            throw new PaymentException(HttpStatus.CONFLICT, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");
        }
        int amount = paymentMapper.sumPendingItemAmount(orderId);
        if (amount != order.totalAmount()) {
            throw new PaymentException(HttpStatus.CONFLICT, "주문 금액이 맞지 않아요.");
        }
        return insert(RESERVATION, orderId, memberId, amount);
    }

    /**
     * [T-21] 양도 결제. 메인 앱이 수락(PAYING)으로 바꾼 양도만, 받는 사람 본인이, 기한 안에, 정가로 결제한다.
     */
    @Transactional
    public Begin beginTransfer(long transferId, long memberId) {
        TransferRow transfer = paymentMapper.lockTransfer(transferId);
        if (transfer == null || transfer.recipientMemberId() != memberId) {
            throw new PaymentException(HttpStatus.NOT_FOUND, "양도를 찾을 수 없어요.");
        }
        PaymentRow existing = paymentMapper.findPayment(TRANSFER, transferId);
        if (existing != null) return new Begin(false, existing);
        if (!"PAYING".equals(transfer.status())) {
            throw new PaymentException(HttpStatus.CONFLICT, "결제할 수 없는 양도예요. (" + transfer.status() + ")");
        }
        if (!transfer.expiresAt().isAfter(LocalDateTime.now(ZONE))) {
            throw new PaymentException(HttpStatus.CONFLICT, "양도 수락 기한이 지났어요.");
        }
        return insert(TRANSFER, transferId, memberId, transfer.price());
    }

    private Begin insert(String orderType, long orderId, long memberId, int amount) {
        paymentMapper.insertPayment(orderType, orderId, memberId, amount);
        return new Begin(true, paymentMapper.findPayment(orderType, orderId));
    }

    /** 승인·거절 결과와 발행할 메시지(아웃박스)를 같은 트랜잭션에 저장한다. 이미 확정된 결과면 아무것도 안 한다 */
    @Transactional
    public boolean complete(PaymentRow payment, boolean approved, String pgTid, String failReason) {
        String status = approved ? "APPROVED" : "FAILED";
        if (paymentMapper.completePayment(payment.paymentId(), status, pgTid, failReason) == 0) return false;
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", payment.orderType());
        message.put("orderId", payment.orderId());
        message.put("memberId", payment.memberId());
        message.put("result", status);
        message.put("amount", payment.amount());
        message.put("pgTid", pgTid);
        String eventType = TRANSFER.equals(payment.orderType()) ? "TRANSFER_PAYMENT_RESULT" : "PAYMENT_RESULT";
        outboxMapper.insertOutbox(payment.orderId(), eventType, toJson(message));
        return true;
    }

    @Transactional
    public void markUnknown(long paymentId) {
        paymentMapper.markUnknown(paymentId);
    }

    /** PG에 넘기는 주문 키. 예매 ID와 양도 ID가 겹치지 않게 종류를 붙인다 (PG 멱등 키) */
    public static String orderKey(String orderType, long orderId) {
        return (TRANSFER.equals(orderType) ? "T-" : "R-") + orderId;
    }

    private String toJson(Map<String, Object> message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
