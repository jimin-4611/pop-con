package com.popcon.ticketing.controller;

import com.popcon.ticketing.service.TicketingRegistrationService;
import org.junit.jupiter.api.Test;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [BBE-8] 숫자가 아닌 티켓팅 ID는 내부 예외 문구("For input string") 없이 고정 문구 {message}로 400 */
class TicketingRegistrationErrorResponseTest {

    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new TicketingRegistrationController(mock(TicketingRegistrationService.class)))
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .build();

    @Test
    void 숫자가_아닌_ID는_고정_문구() throws Exception {
        mvc.perform(get("/api/partner/ticketing/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("'ticketingId' 값의 형식이 올바르지 않아요."));
    }

    @Test
    void long_범위를_넘는_ID도_고정_문구() throws Exception {
        mvc.perform(put("/api/partner/ticketing/99999999999999999999").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("'ticketingId' 값의 형식이 올바르지 않아요."));
    }
}
