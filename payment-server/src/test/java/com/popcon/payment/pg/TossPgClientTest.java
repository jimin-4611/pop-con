package com.popcon.payment.pg;

import com.popcon.payment.pg.PgClient.PgResult;
import com.popcon.payment.pg.PgClient.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** [T-07][T-10] 토스 응답 → 결제 서버 상태 변환과 요청 형식 */
class TossPgClientTest {
    private static final String BASE = "https://api.tosspayments.com";
    private static final String ORDER = "popcon-R12-20261127101500";
    private static final String KEY = "tgen_pk1";
    private static final String BASIC = "Basic " + Base64.getEncoder()
            .encodeToString("test_gsk_unit:".getBytes(StandardCharsets.UTF_8));

    private MockRestServiceServer toss;
    private TossPgClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        toss = MockRestServiceServer.bindTo(builder).build();
        client = new TossPgClient(builder, "test_gck_unit", "test_gsk_unit", BASE);
    }

    private static String payment(String status) {
        return payment(status, ORDER);
    }

    private static String payment(String status, String orderId) {
        return """
                {"paymentKey":"%s","orderId":"%s","status":"%s","totalAmount":30000,"lastTransactionKey":"txk1",
                 "failure":{"code":"REJECT_CARD_PAYMENT","message":"한도초과 혹은 잔액부족으로 결제에 실패했습니다."}}
                """.formatted(KEY, orderId, status);
    }

    private static String error(String code) {
        return "{\"code\":\"" + code + "\",\"message\":\"" + code + " 설명\"}";
    }

    @Test
    void 승인되면_APPROVED이고_거래ID는_결제키() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", BASIC))
                .andExpect(content().json("{\"paymentKey\":\"" + KEY + "\",\"orderId\":\"" + ORDER + "\",\"amount\":30000}"))
                .andRespond(withSuccess(payment("DONE"), MediaType.APPLICATION_JSON));

        PgResult result = client.confirm(ORDER, KEY, 30000);

        assertThat(result.status()).isEqualTo(Status.APPROVED);
        assertThat(result.tid()).isEqualTo(KEY);
        toss.verify();
    }

    @Test
    void 카드_거절이면_결제키로_조회해서_DECLINED() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(error("REJECT_CARD_PAYMENT")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("ABORTED"), MediaType.APPLICATION_JSON));

        PgResult result = client.confirm(ORDER, KEY, 30000);

        assertThat(result.status()).isEqualTo(Status.DECLINED);
        assertThat(result.message()).contains("REJECT_CARD_PAYMENT");
    }

    @Test
    void 이미_처리된_결제면_조회_결과로_APPROVED() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error("ALREADY_PROCESSED_PAYMENT")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("DONE"), MediaType.APPLICATION_JSON));

        assertThat(client.confirm(ORDER, KEY, 30000).status()).isEqualTo(Status.APPROVED);
    }

    @Test
    void 키가_틀려_조회도_거절되면_DECLINED() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(error("UNAUTHORIZED_KEY")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON).body(error("UNAUTHORIZED_KEY")));

        PgResult result = client.confirm(ORDER, KEY, 30000);

        assertThat(result.status()).isEqualTo(Status.DECLINED);
        assertThat(result.message()).contains("UNAUTHORIZED_KEY");
    }

    @Test
    void 인증_만료로_조회가_EXPIRED면_DECLINED() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error("NOT_FOUND_PAYMENT_SESSION")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("EXPIRED"), MediaType.APPLICATION_JSON));

        assertThat(client.confirm(ORDER, KEY, 30000).status()).isEqualTo(Status.DECLINED);
    }

    @Test
    void 승인이_4xx여도_조회가_IN_PROGRESS면_거절로_닫지_않는다() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON).body(error("TOO_MANY_REQUESTS")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("IN_PROGRESS"), MediaType.APPLICATION_JSON));

        PgResult result = client.confirm(ORDER, KEY, 30000);

        assertThat(result.status()).isEqualTo(Status.AUTHORIZED);
        assertThat(result.paymentKey()).isEqualTo(KEY);
    }

    @Test
    void 승인이_4xx여도_조회가_처리_중이면_거절로_닫지_않는다() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON).body(error("PROVIDER_ERROR")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("WAITING_FOR_DEPOSIT"), MediaType.APPLICATION_JSON));

        assertThat(client.confirm(ORDER, KEY, 30000).status()).isEqualTo(Status.PROCESSING);
    }

    @Test
    void 승인이_4xx이고_조회가_429로_거절되면_결과_불명확으로_예외를_던진다() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON).body(error("ALREADY_PROCESSED_PAYMENT")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).contentType(MediaType.APPLICATION_JSON).body(error("TOO_MANY_REQUESTS")));

        assertThatThrownBy(() -> client.confirm(ORDER, KEY, 30000))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("TOO_MANY_REQUESTS");
    }

    @Test
    void 승인이_4xx이고_PG에_결제가_없으면_DECLINED() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body(error("NOT_FOUND_PAYMENT")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body(error("NOT_FOUND_PAYMENT")));

        assertThat(client.confirm(ORDER, KEY, 30000).status()).isEqualTo(Status.DECLINED);
    }

    @Test
    void 승인_최대_소요_시간은_승인과_조회_두_번의_연결_응답_대기_합() {
        assertThat(TossPgClient.MAX_CONFIRM_DURATION).isEqualTo(Duration.ofSeconds(26));
    }

    @Test
    void 다른_주문의_결제키를_보내면_승인되지_않는다() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_JSON).body(error("FORBIDDEN_REQUEST")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("DONE", "someone-elses-order"), MediaType.APPLICATION_JSON));

        assertThat(client.confirm(ORDER, KEY, 30000).status()).isEqualTo(Status.DECLINED);
    }

    @Test
    void 토스_서버_오류는_예외로_던져_UNKNOWN_처리하게_한다() {
        toss.expect(requestTo(BASE + "/v1/payments/confirm")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> client.confirm(ORDER, KEY, 30000)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void 조회_상태_변환() {
        toss.expect(requestTo(BASE + "/v1/payments/orders/" + ORDER))
                .andRespond(withStatus(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON).body(error("NOT_FOUND_PAYMENT")));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("IN_PROGRESS"), MediaType.APPLICATION_JSON));
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY))
                .andRespond(withSuccess(payment("PARTIAL_CANCELED"), MediaType.APPLICATION_JSON));

        assertThat(client.inquire(ORDER, null).status()).isEqualTo(Status.NOT_FOUND);
        PgResult authorized = client.inquire(ORDER, KEY);
        assertThat(authorized.status()).isEqualTo(Status.AUTHORIZED);
        assertThat(authorized.paymentKey()).isEqualTo(KEY);
        assertThat(client.inquire(ORDER, KEY).status()).isEqualTo(Status.APPROVED);
    }

    @Test
    void 부분_취소는_결제키로_멱등키와_함께_요청한다() {
        toss.expect(requestTo(BASE + "/v1/payments/" + KEY + "/cancel")).andExpect(method(HttpMethod.POST))
                .andExpect(header("Idempotency-Key", "RF-7-" + ORDER))
                .andExpect(content().json("{\"cancelAmount\":12000}"))
                .andRespond(withSuccess("{\"status\":\"PARTIAL_CANCELED\",\"lastTransactionKey\":\"txk-cancel\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.cancel(ORDER, KEY, "RF-7", 12000)).isEqualTo("txk-cancel");
        toss.verify();
    }

    @Test
    void 테스트_키_한_쌍이_아니면_서버를_띄우지_않는다() {
        assertThatThrownBy(() -> new TossPgClient(RestClient.builder(), "live_ck_x", "live_sk_x", BASE))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TossPgClient(RestClient.builder(), "test_ck_x", "test_gsk_x", BASE))
                .isInstanceOf(IllegalStateException.class);
    }
}
