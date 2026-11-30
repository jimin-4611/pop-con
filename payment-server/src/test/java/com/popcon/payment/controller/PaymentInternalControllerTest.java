package com.popcon.payment.controller;

import com.popcon.payment.service.OrderType;
import com.popcon.payment.service.PaymentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [F][B-04][P] 내부 결제 API가 메인 앱이 보낸 주문 종류로 결제한다. 종류가 없으면 예매, 양도는 전용 주소로만 */
class PaymentInternalControllerTest {
    private PaymentService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(PaymentService.class);
        mvc = MockMvcBuilders.standaloneSetup(new PaymentInternalController(service)).build();
    }

    @Test
    void 숙소_예약_결제는_주문_종류를_그대로_넘긴다() throws Exception {
        when(service.pay(OrderType.STAY, 9, 3, "pk", "popcon-S9-20261127101500", 200000)).thenReturn("APPROVED");

        mvc.perform(post("/internal/payments").contentType(MediaType.APPLICATION_JSON).content("""
                        {"orderType":"STAY","orderId":9,"memberId":3,"paymentKey":"pk",
                         "orderKey":"popcon-S9-20261127101500","amount":200000}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void 주문_종류가_없는_예전_요청은_좌석_예매로_본다() throws Exception {
        when(service.skip(OrderType.RESERVATION, 12, 3)).thenReturn("APPROVED");

        mvc.perform(post("/internal/payments/skip").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":12,\"memberId\":3}"))
                .andExpect(status().isOk());
        verify(service).skip(OrderType.RESERVATION, 12, 3);
    }

    @Test
    void 양도와_모르는_주문_종류는_일반_결제_주소에서_거절한다() throws Exception {
        mvc.perform(post("/internal/payments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"TRANSFER\",\"orderId\":5,\"memberId\":3}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/payments/checkout").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderType\":\"GIFT\",\"orderId\":5,\"memberId\":3}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("주문 종류가 올바르지 않아요."));
        verify(service, never()).pay(any(), anyLong(), anyLong(), any(), any(), any());
        verify(service, never()).checkout(any(), anyLong(), anyLong());
    }
}
