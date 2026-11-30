package com.popcon.orderpayment.service;

import com.popcon.common.constant.Policy;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPaymentStatus;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPhase;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PayRequest;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PaymentMode;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * [F][B-04][P] 펀딩 후원·숙소 예약·입장권 결제. 좌석 예매(PaymentRequestService)와 같은 흐름이다.
 * 토스: 결제 준비(checkout) → 화면이 토스 결제창을 연다 → 인증 결과(paymentKey)로 결제 요청.
 * 모의 PG: 결제 준비 직후 화면이 paymentKey 없이 바로 결제 요청.
 * 금액은 결제 서버가 주문 행에서 다시 계산하므로 화면에서 온 금액은 쓰지 않는다 (토스 인증 금액과 맞는지만 결제 서버가 본다).
 * 확정은 RabbitMQ 결제 결과 메시지(PaymentResultListener → applyPaymentResult)로 따로 오므로 화면은 상태를 조회해 기다린다.
 * 결제 서버가 없는 환경(local 프로필)에서는 결제를 받지 않고, 결제 건너뛰기(테스트)만 도메인 서비스가 직접 확정한다.
 */
@Service
public class OrderPaymentService {
    private static final Logger log = LoggerFactory.getLogger(OrderPaymentService.class);

    private final Map<OrderPaymentType, PayableOrder> orders = new EnumMap<>(OrderPaymentType.class);
    private final OrderPaymentLedger ledger;
    private final ObjectProvider<OrderPaymentGateway> gateway;
    private final boolean skipAllowed;

    public OrderPaymentService(List<PayableOrder> payableOrders, OrderPaymentLedger ledger,
                               ObjectProvider<OrderPaymentGateway> gateway,
                               @Value("${popcon.payment.allow-skip:false}") boolean skipAllowed) {
        for (PayableOrder order : payableOrders) {
            if (orders.put(order.type(), order) != null) {
                throw new IllegalStateException("같은 주문 종류를 처리하는 서비스가 둘: " + order.type());
            }
        }
        this.ledger = ledger;
        this.gateway = gateway;
        this.skipAllowed = skipAllowed;
    }

    public PaymentMode mode() {
        return new PaymentMode(gateway.getIfAvailable() != null, skipAllowed);
    }

    /** 결제창을 열기 전. 결제 서버가 주문을 확인하고 주문 키·금액을 정한다 (이미 결제가 시작됐으면 그 상태) */
    public PaymentCheckout checkout(OrderPaymentType type, long orderId, long memberId) {
        requireOwn(type, memberId, orderId);
        return online().checkout(type, orderId, memberId);
    }

    public OrderPaymentStatus pay(OrderPaymentType type, long orderId, long memberId, PayRequest request) {
        requireOwn(type, memberId, orderId);
        OrderPaymentGateway server = online();
        // 이미 결제가 시작된 주문(버튼 연타, 결제창 결과 페이지 새로고침)이면 결제 서버를 다시 부르지 않는다
        if (ledger.paymentStatus(type, orderId) == null && !server.pay(type, orderId, memberId, request)) {
            requireStarted(type, orderId);
        }
        return status(type, orderId, memberId);
    }

    /**
     * 테스트 환경 전용 결제 건너뛰기 (popcon.payment.allow-skip). 결제 서버가 있으면 좌석 예매처럼 PG 없이 승인으로 기록하고
     * 확정은 결제 결과 메시지로 온다. 결제 서버가 없으면 도메인 서비스가 바로 확정한다.
     */
    public OrderPaymentStatus skip(OrderPaymentType type, long orderId, long memberId) {
        if (!skipAllowed) throw new OrderPaymentException(HttpStatus.FORBIDDEN, "이 환경에서는 결제를 건너뛸 수 없어요.");
        PayableOrder order = requireOwn(type, memberId, orderId);
        OrderPaymentGateway server = gateway.getIfAvailable();
        if (server == null) {
            order.confirmWithoutPayment(memberId, orderId);
        } else if (ledger.paymentStatus(type, orderId) == null && !server.skip(type, orderId, memberId)) {
            requireStarted(type, orderId);
        }
        return status(type, orderId, memberId);
    }

    public OrderPaymentStatus status(OrderPaymentType type, long orderId, long memberId) {
        OrderSnapshot order = orders.get(type).findOrder(memberId, orderId);
        if (order == null) throw notFound();
        String payment = ledger.paymentStatus(type, orderId);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        return new OrderPaymentStatus(type.slug(), orderId, displayStatus(order, payment, now), order.orderStatus(),
                payment, order.amount(), order.phase() == OrderPhase.PENDING ? order.expiresAt() : null, now);
    }

    /** 이 결제 결과가 이 서비스가 맡는 주문 종류인지 (PaymentResultListener가 나눠 보낸다) */
    public boolean handles(PaymentResultMessage message) {
        return OrderPaymentType.fromOrderType(message.type()).isPresent();
    }

    public void applyPaymentResult(PaymentResultMessage message) {
        OrderPaymentType type = OrderPaymentType.fromOrderType(message.type()).orElseThrow();
        orders.get(type).applyPaymentResult(message.orderId(), "APPROVED".equals(message.result()));
    }

    static String displayStatus(OrderSnapshot order, String payment, LocalDateTime now) {
        boolean failed = "FAILED".equals(payment);
        return switch (order.phase()) {
            case PAID -> "CONFIRMED";
            case EXPIRED -> "EXPIRED";
            case CANCELLED -> failed ? "FAILED" : "CANCELLED";
            case PENDING -> {
                if (payment != null) yield failed ? "FAILED" : "CONFIRMING";
                // 스케줄러가 아직 만료 처리하지 않았어도 기한이 지났으면 만료로 보여 준다
                yield order.expiresAt() != null && !order.expiresAt().isAfter(now) ? "EXPIRED" : "HOLDING";
            }
        };
    }

    private PayableOrder requireOwn(OrderPaymentType type, long memberId, long orderId) {
        PayableOrder order = orders.get(type);
        if (order == null || order.findOrder(memberId, orderId) == null) throw notFound();
        return order;
    }

    private OrderPaymentGateway online() {
        OrderPaymentGateway server = gateway.getIfAvailable();
        if (server == null) {
            throw new OrderPaymentException(HttpStatus.SERVICE_UNAVAILABLE, "이 환경에서는 결제 서버를 쓸 수 없어요.");
        }
        return server;
    }

    private void requireStarted(OrderPaymentType type, long orderId) {
        if (ledger.paymentStatus(type, orderId) == null) {
            log.warn("[결제] 결제가 시작되지 않음 type={} orderId={}", type, orderId);
            throw new OrderPaymentException(HttpStatus.SERVICE_UNAVAILABLE, "결제 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
        }
    }

    private static OrderPaymentException notFound() {
        return new OrderPaymentException(HttpStatus.NOT_FOUND, "주문을 찾을 수 없어요.");
    }
}
