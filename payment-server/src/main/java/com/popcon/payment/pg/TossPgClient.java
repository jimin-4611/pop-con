package com.popcon.payment.pg;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

/**
 * [T-07][T-10] 토스페이먼츠 테스트 모드. API 개별 연동 키(test_ck / test_sk)와 결제위젯 키(test_gck / test_gsk) 모두 쓴다.
 * 시크릿 키는 환경변수로만 받는다. 테스트 키가 아니면 서버를 띄우지 않는다 (AGENTS.md 12장: PG 테스트 모드까지만).
 * PG 거래 ID(payment.pg_tid)는 토스 paymentKey다. 위젯 키로는 주문번호 조회가 안 돼서 조회·취소는 paymentKey로 한다.
 * - 승인: POST /v1/payments/confirm. 4xx(카드 거절·인증 만료·이미 처리됨)면 조회로 실제 상태를 확인해 정한다.
 *   조회가 승인 → 승인, 실패로 끝남(ABORTED·EXPIRED)·결제 없음 → 거절, 그 밖(처리 중·조회 실패)은 결과 불명확으로 남긴다
 * - 조회: GET /v1/payments/{paymentKey} (paymentKey를 모르면 GET /v1/payments/orders/{orderId})
 * - 취소: POST /v1/payments/{paymentKey}/cancel (Idempotency-Key = 환불 취소 키)
 */
@Component
@Profile("payment")
@ConditionalOnProperty(name = "popcon.pg.provider", havingValue = "toss")
public class TossPgClient implements PgClient {
    private static final Logger log = LoggerFactory.getLogger(TossPgClient.class);
    static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    static final Duration READ_TIMEOUT = Duration.ofSeconds(10);
    /** 승인 한 번이 걸릴 수 있는 최대 시간: 승인 요청 + (4xx면) 조회 요청. 결과 재확인은 이보다 늦게 시작해야 한다 */
    public static final Duration MAX_CONFIRM_DURATION = CONNECT_TIMEOUT.plus(READ_TIMEOUT).multipliedBy(2);
    /** 조회가 이 코드로 거절되면 결제가 없거나 키가 틀린 것이라 승인될 수 없다. 429 같은 나머지 4xx는 결과 불명확 */
    private static final Set<HttpStatusCode> DEFINITE_INQUIRY_REJECTIONS = Set.of(
            HttpStatus.BAD_REQUEST, HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN, HttpStatus.NOT_FOUND);

    private final RestClient rest;
    private final String clientKey;

    @Autowired
    public TossPgClient(RestClient.Builder builder, Environment env) {
        // 승인은 보통 몇 초 안에 끝난다. 결과 재확인(PaymentService)이 MAX_CONFIRM_DURATION보다 늦게 시작해야 겹치지 않는다
        this(builder.requestFactory(ClientHttpRequestFactoryBuilder.detect().build(ClientHttpRequestFactorySettings.defaults()
                        .withConnectTimeout(CONNECT_TIMEOUT)
                        .withReadTimeout(READ_TIMEOUT))),
                env.getProperty("popcon.pg.toss.client-key", ""),
                env.getProperty("popcon.pg.toss.secret-key", ""),
                env.getProperty("popcon.pg.toss.base-url", "https://api.tosspayments.com"));
    }

    TossPgClient(RestClient.Builder builder, String clientKey, String secretKey, String baseUrl) {
        this.clientKey = clientKey.trim();
        boolean apiKeys = this.clientKey.startsWith("test_ck_") && secretKey.trim().startsWith("test_sk_");
        boolean widgetKeys = this.clientKey.startsWith("test_gck_") && secretKey.trim().startsWith("test_gsk_");
        if (!apiKeys && !widgetKeys) {
            throw new IllegalStateException("토스 테스트 키 한 쌍이 필요해요. TOSS_CLIENT_KEY·TOSS_SECRET_KEY에 "
                    + "test_ck_·test_sk_(API 개별 연동) 또는 test_gck_·test_gsk_(결제위젯)를 넣어 주세요.");
        }
        String basic = Base64.getEncoder().encodeToString((secretKey.trim() + ":").getBytes(StandardCharsets.UTF_8));
        this.rest = builder
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Basic " + basic)
                .build();
    }

    @Override
    public String provider() {
        return "TOSS";
    }

    @Override
    public String clientKey() {
        return clientKey;
    }

    @Override
    public PgResult confirm(String orderKey, String paymentKey, int amount) {
        try {
            return toResult(rest.post()
                    .uri("/v1/payments/confirm")
                    .body(Map.of("paymentKey", paymentKey, "orderId", orderKey, "amount", amount))
                    .retrieve()
                    .body(Map.class));
        } catch (HttpClientErrorException e) {
            String reason = errorMessage(e);
            log.info("[T-07] 토스 승인 거절 order={} : {}", orderKey, reason);
            // ALREADY_PROCESSED_PAYMENT처럼 이미 승인됐거나 앞선 승인 요청이 아직 처리 중일 수 있어 실제 상태를 확인한다.
            // 거절로 닫으면 메인 앱이 좌석을 반환하므로, 승인될 수 없다고 확실할 때만 거절로 닫는다. 5xx·네트워크 오류는 그대로 던진다
            PgResult now;
            try {
                now = inquire(orderKey, paymentKey);
            } catch (HttpClientErrorException inquiryRejected) {
                if (!DEFINITE_INQUIRY_REJECTIONS.contains(inquiryRejected.getStatusCode())) {
                    throw new IllegalStateException("토스 승인 거절 뒤 조회 실패, 결과 불명확: " + errorMessage(inquiryRejected),
                            inquiryRejected);
                }
                log.warn("[T-07] 토스 조회도 거절 order={} : {}", orderKey, errorMessage(inquiryRejected));
                return new PgResult(Status.DECLINED, paymentKey, paymentKey, reason, orderKey);
            }
            return switch (now.status()) {
                case DECLINED, NOT_FOUND -> new PgResult(Status.DECLINED, paymentKey, paymentKey, reason, orderKey);
                // IN_PROGRESS(AUTHORIZED)·처리 중은 결과를 정하지 않는다 → 재확인이 다시 묻는다
                case APPROVED, PROCESSING, AUTHORIZED -> now;
            };
        }
    }

    @Override
    public PgResult inquire(String orderKey, String paymentKey) {
        try {
            var request = paymentKey == null
                    ? rest.get().uri("/v1/payments/orders/{orderId}", orderKey)
                    : rest.get().uri("/v1/payments/{paymentKey}", paymentKey);
            PgResult result = toResult(request.retrieve().body(Map.class));
            if (!orderKey.equals(result.orderKey())) {
                // 다른 주문의 결제 키 → 이 주문에는 PG 결제가 없다 (거절·실패로 닫혀 좌석이 반환된다)
                log.warn("[T-07] 토스 결제의 주문번호가 다름 order={} pg={}", orderKey, result.orderKey());
                return new PgResult(Status.NOT_FOUND, null, null, null, orderKey);
            }
            return result;
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode() == HttpStatus.NOT_FOUND) return new PgResult(Status.NOT_FOUND, null, null, null, orderKey);
            throw e;
        }
    }

    @Override
    public String cancel(String orderKey, String paymentKey, String cancelKey, int amount) {
        String key = paymentKey != null ? paymentKey : inquire(orderKey, null).paymentKey();
        if (key == null) throw new IllegalStateException("PG에 결제가 없어 취소할 수 없음 order=" + orderKey);
        try {
            Map<?, ?> body = rest.post()
                    .uri("/v1/payments/{paymentKey}/cancel", key)
                    .header("Idempotency-Key", cancelKey + "-" + orderKey)
                    .body(Map.of("cancelReason", "POP-CON 환불", "cancelAmount", amount))
                    .retrieve()
                    .body(Map.class);
            Object tid = body == null ? null : body.get("lastTransactionKey");
            if (tid == null) throw new IllegalStateException("토스 취소 응답에 거래 키가 없음");
            return tid.toString();
        } catch (HttpClientErrorException e) {
            throw new IllegalStateException("토스 취소 거절: " + errorMessage(e), e);
        }
    }

    /**
     * 토스 결제 상태 → 결제 서버 상태. 취소된 결제도 한 번은 승인된 것이라 APPROVED (환불은 payment_refund가 따로 관리).
     * 거래 ID(tid)는 paymentKey (나중에 조회·취소할 때 쓴다)
     */
    private static PgResult toResult(Map<?, ?> body) {
        if (body == null) throw new IllegalStateException("토스 응답 본문 없음");
        String status = String.valueOf(body.get("status"));
        String paymentKey = text(body.get("paymentKey"));
        String orderKey = text(body.get("orderId"));
        return switch (status) {
            case "DONE", "CANCELED", "PARTIAL_CANCELED" -> new PgResult(Status.APPROVED, paymentKey, paymentKey, null, orderKey);
            case "ABORTED", "EXPIRED" ->
                    new PgResult(Status.DECLINED, paymentKey, paymentKey, failureMessage(body, status), orderKey);
            case "IN_PROGRESS" -> new PgResult(Status.AUTHORIZED, paymentKey, paymentKey, null, orderKey);
            default -> new PgResult(Status.PROCESSING, paymentKey, paymentKey, null, orderKey);
        };
    }

    private static String failureMessage(Map<?, ?> body, String status) {
        if (body.get("failure") instanceof Map<?, ?> failure && failure.get("message") != null) {
            return failure.get("message").toString();
        }
        return "토스 결제 " + status;
    }

    private static String errorMessage(HttpClientErrorException e) {
        Map<?, ?> error = e.getResponseBodyAs(Map.class);
        if (error == null) return e.getStatusCode().toString();
        return error.get("code") + ": " + error.get("message");
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }
}
