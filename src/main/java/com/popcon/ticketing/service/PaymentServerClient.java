package com.popcon.ticketing.service;

import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Map;

/** [T-07][T-21] 결제 서버 내부 API 중 결제 준비(결제창에 넘길 주문 키·금액) 호출 */
@Component
@Profile("cluster")
public class PaymentServerClient {
    private static final Logger log = LoggerFactory.getLogger(PaymentServerClient.class);

    private final RestClient paymentRestClient;

    /**
     * 결제 서버가 결제 준비 응답으로 마지막에 알려 준 PG (MOCK / TOSS). 이 서버가 아직 결제 준비를 부른 적이 없으면 null.
     * PG는 결제 서버 설정(popcon.pg.provider)으로 정해져 실행 중에는 바뀌지 않는다
     */
    private volatile String knownProvider;

    public PaymentServerClient(RestClient paymentRestClient) {
        this.paymentRestClient = paymentRestClient;
    }

    /**
     * [T-07] 결제창 인증 결과(paymentKey·orderKey)가 있어야 승인할 수 있는 PG인지 (토스).
     * PG를 아직 모르면 false: 예전처럼 결제 서버가 확인하고 거절한다
     */
    public boolean requiresPaymentKey() {
        return "TOSS".equals(knownProvider);
    }

    /** orderType: RESERVATION / TRANSFER. 결제 서버의 4xx 메시지는 그대로 화면에 보여 준다 */
    public PaymentCheckout checkout(String orderType, long orderId, long memberId) {
        try {
            PaymentCheckout checkout = paymentRestClient.post()
                    .uri("/internal/payments/checkout")
                    .body(Map.of("orderType", orderType, "orderId", orderId, "memberId", memberId))
                    .retrieve()
                    .body(PaymentCheckout.class);
            if (checkout == null) throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "결제를 준비하지 못했어요.");
            if (checkout.provider() != null) knownProvider = checkout.provider();
            return checkout;
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.is4xxClientError()) {
                Map<?, ?> body = e.getResponseBodyAs(Map.class);
                Object message = body == null ? null : body.get("message");
                throw new BookingException(HttpStatus.valueOf(code.value()),
                        message == null ? "결제를 시작할 수 없어요." : message.toString());
            }
            log.warn("[T-07] 결제 준비 실패 type={} orderId={} status={}", orderType, orderId, code);
            throw unavailable();
        } catch (ResourceAccessException e) {
            log.warn("[T-07] 결제 준비 응답 없음 type={} orderId={} : {}", orderType, orderId, e.getMessage());
            throw unavailable();
        }
    }

    private static BookingException unavailable() {
        return new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "결제 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
    }
}
