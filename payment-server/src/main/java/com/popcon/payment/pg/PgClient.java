package com.popcon.payment.pg;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

/**
 * [T-07][T-10] PG 테스트 승인·취소 API 호출. 지금은 모의 PG를 부르고, 실제 PG 테스트 모드로 바꿀 때 이 클래스만 바꾼다.
 * 네트워크 오류·시간 초과는 예외 그대로 던져 호출한 쪽이 결과 불명확(UNKNOWN) 또는 재시도로 처리한다.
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

    /** 같은 주문 키로 다시 불러도 PG는 결제를 한 번만 승인한다 (멱등 키 = orderKey) */
    public PgResult confirm(String orderKey, int amount) {
        return toResult(pgRestClient.post()
                .uri("/mock-pg/v1/payments/confirm")
                .body(Map.of("orderKey", orderKey, "amount", amount))
                .retrieve()
                .body(Map.class));
    }

    /** 결제 서버가 승인 응답을 저장하지 못한 경우 PG에 결과를 다시 물어본다 */
    public PgResult inquire(String orderKey) {
        try {
            return toResult(pgRestClient.get()
                    .uri("/mock-pg/v1/payments/{orderKey}", orderKey)
                    .retrieve()
                    .body(Map.class));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) return new PgResult(Status.NOT_FOUND, null, null);
            throw e;
        }
    }

    /**
     * [T-10] 부분 취소(환불). 같은 cancelKey로 다시 불러도 PG는 한 번만 취소한다.
     * @return PG 취소 거래 ID. 거절되면 예외 (호출한 쪽이 재시도 대상으로 남긴다)
     */
    public String cancel(String orderKey, String cancelKey, int amount) {
        Map<?, ?> body = pgRestClient.post()
                .uri("/mock-pg/v1/payments/{orderKey}/cancel", orderKey)
                .body(Map.of("cancelKey", cancelKey, "amount", amount))
                .retrieve()
                .body(Map.class);
        if (body == null || !"CANCELLED".equals(body.get("status"))) {
            throw new IllegalStateException("PG 취소 거절: " + (body == null ? "응답 없음" : body.get("message")));
        }
        return String.valueOf(body.get("cancelTid"));
    }

    private static PgResult toResult(Map<?, ?> body) {
        if (body == null) throw new IllegalStateException("PG 응답 본문 없음");
        Object tid = body.get("tid");
        Object message = body.get("message");
        return new PgResult(Status.valueOf(String.valueOf(body.get("status"))),
                tid == null ? null : tid.toString(), message == null ? null : message.toString());
    }
}
