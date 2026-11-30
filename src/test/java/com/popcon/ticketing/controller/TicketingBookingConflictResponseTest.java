package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.service.PaymentRequestService;
import com.popcon.ticketing.service.SeatHoldService;
import com.popcon.ticketing.service.SeatTakenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [T-06] 선점 409 응답에 잡힌 좌석과 대체 좌석이 실린다 (화면이 전체 좌석을 다시 받지 않게) */
class TicketingBookingConflictResponseTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void conflictBodyCarriesTakenAndSuggestedSeats() throws Exception {
        SeatHoldService holds = mock(SeatHoldService.class);
        when(holds.hold(5L, 3L, List.of(1L, 2L))).thenThrow(
                new SeatTakenException("이미 다른 분이 선택한 좌석이에요.", List.of(2L)).withSuggestions(List.of(3L, 4L)));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new TicketingBookingController(holds, mock(PaymentRequestService.class)))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        LoginMember member = mock(LoginMember.class);
        when(member.getMemberId()).thenReturn(3L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));

        mvc.perform(post("/api/ticketing/5/holds").contentType("application/json").content("{\"seatIds\":[1,2]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 다른 분이 선택한 좌석이에요."))
                .andExpect(jsonPath("$.takenSeatIds[0]").value(2))
                .andExpect(jsonPath("$.suggestedSeatIds.length()").value(2))
                .andExpect(jsonPath("$.suggestedSeatIds[1]").value(4));
    }
}
