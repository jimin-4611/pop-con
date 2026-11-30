package com.popcon.orderpayment.service;

import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PayRequest;
import com.popcon.ticketing.service.PaymentServerClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** [F][B-04][P] 결제 서버 내부 API 호출: 좌석 예매와 같은 주소에 주문 종류를 붙여 보내고, 4xx 메시지는 화면에 그대로 */
class OrderPaymentGatewayTest {
    private MockRestServiceServer server;
    private OrderPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://payment");
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new OrderPaymentGateway(mock(PaymentServerClient.class), builder.build());
    }

    @Test
    void 결제_요청에_주문_종류와_토스_인증_결과를_싣는다() {
        server.expect(requestTo("http://payment/internal/payments")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"orderType":"FUNDING","orderId":900,"memberId":7,"paymentKey":"pk",
                         "orderKey":"popcon-F900-20261201120000","amount":30000}"""))
                .andRespond(withSuccess("{\"orderId\":900,\"status\":\"APPROVED\"}", MediaType.APPLICATION_JSON));

        assertThat(gateway.pay(OrderPaymentType.FUNDING, 900, 7,
                new PayRequest("pk", "popcon-F900-20261201120000", 30000))).isTrue();
        server.verify();
    }

    @Test
    void 결제_서버가_거절하면_그_메시지로_같은_상태_코드를_돌려준다() {
        server.expect(requestTo("http://payment/internal/payments/skip"))
                .andExpect(content().json("{\"orderType\":\"ENTRY\",\"orderId\":4,\"memberId\":7}"))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"message\":\"결제 시간이 지났어요. 다시 주문해 주세요.\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> gateway.skip(OrderPaymentType.ENTRY, 4, 7))
                .isInstanceOfSatisfying(OrderPaymentException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).isEqualTo("결제 시간이 지났어요. 다시 주문해 주세요.");
                });
    }

    @Test
    void 결제_서버_오류는_예외_대신_false로_알려_결제_기록으로_이어가게_한다() {
        server.expect(requestTo("http://payment/internal/payments")).andRespond(withServerError());

        assertThat(gateway.pay(OrderPaymentType.STAY, 9, 7, new PayRequest(null, null, null))).isFalse();
    }
}
