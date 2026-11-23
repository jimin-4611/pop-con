package com.popcon.payment.pg;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * [T-07] PG 테스트 승인 API 호출. 지금은 모의 PG를 부르고, 실제 PG 테스트 모드로 바꿀 때 이 클래스만 바꾼다.
 * 네트워크 오류·시간 초과는 예외 그대로 던져 호출한 쪽이 결과 불명확(UNKNOWN)으로 처리한다.
 */
@Component
@Profile("payment")
public class PgClient {
    public enum Status { APPROVED, DECLINED, PROCESSING, NOT_FOUND }

    public record PgResult(Status status, String tid, String message) {}

    private final RestClient pgRestClient;

    public PgClient(RestClient pgRestClient) {
        this.pgRestClient = pgRestClient;
    }

    /** 같은 orderId로 다시 불러도 PG는 결제를 한 번만 승인한다 (멱등 키 = orderId) */
    public PgResult confirm(long orderId, int amount) {
        return toResult(pgRestClient.post()
                .uri("/mock-pg/v1/payments/confirm")
                .body(Map.of("orderId", orderId, "amount", amount))
                .retrieve()
                .body(Map.class));
    }

    /** 결제 서버가 승인 응답을 저장하지 못한 경우 PG에 결과를 다시 물어본다 */
    public PgResult inquire(long orderId) {
        try {
            return toResult(pgRestClient.get()
                    .uri("/mock-pg/v1/payments/{orderId}", orderId)
                    .retrieve()
                    .body(Map.class));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) return new PgResult(Status.NOT_FOUND, null, null);
            throw e;
        }
    }

    private static PgResult toResult(Map<?, ?> body) {
        if (body == null) throw new IllegalStateException("PG 응답 본문 없음");
        Object tid = body.get("tid");
        Object message = body.get("message");
        return new PgResult(Status.valueOf(String.valueOf(body.get("status"))),
                tid == null ? null : tid.toString(), message == null ? null : message.toString());
    }
}
