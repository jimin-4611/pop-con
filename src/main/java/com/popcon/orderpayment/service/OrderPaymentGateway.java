package com.popcon.orderpayment.service;

import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.service.PaymentServerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.HashMap;
import java.util.Map;

/**
 * [F][B-04][P] 결제 서버 내부 API 호출 (좌석 예매와 같은 /internal/payments, 주문 종류만 다르다).
 * 결제 서버가 있는 cluster 프로필에서만 뜬다. 없으면 OrderPaymentService가 결제를 막고 결제 건너뛰기만 직접 처리한다.
 */
@Component
@Profile("cluster")
public class OrderPaymentGateway {
    private static final Logger log = LoggerFactory.getLogger(OrderPaymentGateway.class);

    private final PaymentServerClient paymentServer;
    private final RestClient paymentRestClient;

    public OrderPaymentGateway(PaymentServerClient paymentServer, RestClient paymentRestClient) {
        this.paymentServer = paymentServer;
        this.paymentRestClient = paymentRestClient;
    }

    public PaymentCheckout checkout(OrderPaymentType type, long orderId, long memberId) {
        return paymentServer.checkout(type.name(), orderId, memberId);
    }

    /** @return 결제 서버가 응답했으면 true. 응답이 없거나 5xx면 false (결제가 시작됐는지는 부른 쪽이 결제 기록으로 본다) */
    public boolean pay(OrderPaymentType type, long orderId, long memberId, PayRequest request) {
        return post("/internal/payments", type, orderId, memberId, request);
    }

    public boolean skip(OrderPaymentType type, long orderId, long memberId) {
        return post("/internal/payments/skip", type, orderId, memberId, new PayRequest(null, null, null));
    }

    private boolean post(String uri, OrderPaymentType type, long orderId, long memberId, PayRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderType", type.name());
        body.put("orderId", orderId);
        body.put("memberId", memberId);
        body.put("paymentKey", request.paymentKey());
        body.put("orderKey", request.orderKey());
        body.put("amount", request.amount());
        try {
            paymentRestClient.post().uri(uri).body(body).retrieve().toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.is4xxClientError()) {
                Map<?, ?> error = e.getResponseBodyAs(Map.class);
                Object message = error == null ? null : error.get("message");
                throw new OrderPaymentException(HttpStatus.valueOf(code.value()),
                        message == null ? "결제를 시작할 수 없어요." : message.toString());
            }
            log.warn("[결제] 결제 서버 오류 type={} orderId={} status={}", type, orderId, code);
            return false;
        } catch (ResourceAccessException e) {
            // 응답 시간 초과면 결제 서버가 이미 승인을 진행 중일 수 있다 → 결제 기록으로 이어간다
            log.warn("[결제] 결제 서버 응답 없음 type={} orderId={} : {}", type, orderId, e.getMessage());
            return false;
        }
    }
}
