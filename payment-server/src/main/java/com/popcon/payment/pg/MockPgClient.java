package com.popcon.payment.pg;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/** [T-07] 모의 PG(MockPgController) 호출. 부하 테스트와 PG 키가 없는 개발 환경의 기본값 */
@Component
@Profile("payment")
@ConditionalOnProperty(name = "popcon.pg.provider", havingValue = "mock", matchIfMissing = true)
public class MockPgClient implements PgClient {
    private final RestClient rest;

    public MockPgClient(RestClient.Builder builder, Environment env) {
        var settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(2))
                .withReadTimeout(Duration.ofSeconds(5));
        this.rest = builder
                .baseUrl(env.getRequiredProperty("popcon.pg.base-url"))
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(settings))
                .build();
    }

    @Override
    public String provider() {
        return "MOCK";
    }

    @Override
    public String clientKey() {
        return null;
    }

    @Override
    public PgResult confirm(String orderKey, String paymentKey, int amount) {
        return toResult(rest.post()
                .uri("/mock-pg/v1/payments/confirm")
                .body(Map.of("orderKey", orderKey, "amount", amount))
                .retrieve()
                .body(Map.class));
    }

    @Override
    public PgResult inquire(String orderKey, String paymentKey) {
        try {
            return toResult(rest.get()
                    .uri("/mock-pg/v1/payments/{orderKey}", orderKey)
                    .retrieve()
                    .body(Map.class));
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) return new PgResult(Status.NOT_FOUND, null, null, null, orderKey);
            throw e;
        }
    }

    @Override
    public String cancel(String orderKey, String paymentKey, String cancelKey, int amount) {
        Map<?, ?> body = rest.post()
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
                tid == null ? null : tid.toString(), null, message == null ? null : message.toString(),
                String.valueOf(body.get("orderKey")));
    }
}
