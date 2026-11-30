package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.service.PaymentRequestService;
import com.popcon.ticketing.service.SeatHoldService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [T-07] 정지 계정은 기존 예매 조회는 되고(AGENTS.md 7장) 새 선점은 안 된다 */
class TicketingBookingControllerTest {
    private static final long MEMBER = 3L;

    private SeatHoldService holds;
    private PaymentRequestService payments;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        holds = mock(SeatHoldService.class);
        payments = mock(PaymentRequestService.class);
        mvc = MockMvcBuilders.standaloneSetup(new TicketingBookingController(holds, payments))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        LoginMember member = mock(LoginMember.class);
        when(member.getMemberId()).thenReturn(MEMBER);
        when(member.isSuspended()).thenReturn(true);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 정지_계정도_내_예매_상태는_볼_수_있다() throws Exception {
        mvc.perform(get("/api/ticketing/reservations/77")).andExpect(status().isOk());
        verify(payments).status(77L, MEMBER);
    }

    @Test
    void 정지_계정은_새로_선점할_수_없다() throws Exception {
        mvc.perform(post("/api/ticketing/5/holds").contentType("application/json").content("{\"seatIds\":[1]}"))
                .andExpect(status().isForbidden());
        verify(holds, never()).hold(anyLong(), anyLong(), anyList());
    }
}
