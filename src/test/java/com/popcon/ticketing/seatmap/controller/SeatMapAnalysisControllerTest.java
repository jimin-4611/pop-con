package com.popcon.ticketing.seatmap.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [T-02] 분석 API 응답 모양: 실패는 {"message": 한국어}와 상태 코드, 성공은 정규화 결과 */
class SeatMapAnalysisControllerTest {
    private static final long MEMBER = 9L;
    private static final MockMultipartFile PNG = new MockMultipartFile("image", "map.png", "image/png", new byte[]{1});

    private SeatMapAnalysisService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(SeatMapAnalysisService.class);
        mvc = MockMvcBuilders.standaloneSetup(new SeatMapAnalysisController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .build();
        LoginMember member = mock(LoginMember.class);
        when(member.getMemberId()).thenReturn(MEMBER);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(member, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void AI_상태를_알려준다() throws Exception {
        when(service.isEnabled()).thenReturn(true);

        mvc.perform(get("/api/partner/seat-map/ai-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));
    }

    @ParameterizedTest
    @EnumSource(Reason.class)
    void 거절_이유마다_상태_코드와_한국어_메시지를_준다(Reason reason) throws Exception {
        when(service.analyze(eq(MEMBER), any())).thenThrow(new SeatMapAnalysisException(reason));

        mvc.perform(multipart("/api/partner/seat-map/analyze").file(PNG))
                .andExpect(status().is(reason.status().value()))
                .andExpect(jsonPath("$.message").value(reason.message()));
    }

    @Test
    void 사진_파트가_없으면_400() throws Exception {
        mvc.perform(multipart("/api/partner/seat-map/analyze")
                        .file(new MockMultipartFile("photo", "map.png", "image/png", new byte[]{1})))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Reason.INVALID_IMAGE.message()));
    }

    @Test
    void 성공_응답은_계약의_JSON_모양이다() throws Exception {
        var section = new SeatMapAnalysisResponse.Section(SeatMapAnalysisResponse.SectionKind.SEATS, "1층", "A구역",
                "VIP석", 2, List.of(14, 15), List.of(15, 14), "C", SeatMapAnalysisResponse.FrontEdge.LEFT,
                SeatMapAnalysisResponse.Numbering.RTL, 0.05, 0.15, 0.3, 0.55, 0);
        var body = new SeatMapAnalysisResponse(true, "읽었어요.",
                new SeatMapAnalysisResponse.Stage(true, 0.3, 0.02, 0.7, 0.08),
                List.of(new SeatMapAnalysisResponse.Grade("VIP석")), List.of(section),
                List.of(new SeatMapAnalysisResponse.Facility(SeatMapAnalysisResponse.FacilityType.ENTRANCE, "GATE 1",
                        0, 0.4, 0.03, 0.45)));
        when(service.analyze(eq(MEMBER), any())).thenReturn(body);

        mvc.perform(multipart("/api/partner/seat-map/analyze").file(PNG))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seatMap").value(true))
                .andExpect(jsonPath("$.stage.found").value(true))
                .andExpect(jsonPath("$.grades[0].name").value("VIP석"))
                .andExpect(jsonPath("$.sections[0].kind").value("SEATS"))
                .andExpect(jsonPath("$.sections[0].rowSeats[1]").value(15))
                .andExpect(jsonPath("$.sections[0].seatStarts[0]").value(15))
                .andExpect(jsonPath("$.sections[0].seatStarts[1]").value(14))
                .andExpect(jsonPath("$.sections[0].firstRowLabel").value("C"))
                .andExpect(jsonPath("$.sections[0].frontEdge").value("LEFT"))
                .andExpect(jsonPath("$.sections[0].numbering").value("RTL"))
                .andExpect(jsonPath("$.sections[0].seatCount").doesNotExist())
                .andExpect(jsonPath("$.facilities[0].type").value("ENTRANCE"));
    }
}
