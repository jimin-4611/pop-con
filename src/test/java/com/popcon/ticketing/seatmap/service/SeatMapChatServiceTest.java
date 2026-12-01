package com.popcon.ticketing.seatmap.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.ticketing.seatmap.ai.SeatMapChatReading;
import com.popcon.ticketing.seatmap.ai.SeatMapDesigner;
import com.popcon.ticketing.seatmap.ai.SeatMapReading;
import com.popcon.ticketing.seatmap.dto.SeatMapChatRequest;
import com.popcon.ticketing.seatmap.dto.SeatMapChatRequest.Turn;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-02] AI 대화 규칙: 주최사만, 마지막 말은 사용자, 시간당 횟수 제한, 바뀐 배치도만 돌려준다 */
class SeatMapChatServiceTest {
    private static final long MEMBER = 5L;

    private TicketingRegistrationRepository organizers;
    private SeatMapAiRateRepository rate;
    private SeatMapDesigner designer;
    private SeatMapChatService service;

    @BeforeEach
    void setUp() {
        organizers = mock(TicketingRegistrationRepository.class);
        rate = mock(SeatMapAiRateRepository.class);
        designer = mock(SeatMapDesigner.class);
        service = new SeatMapChatService(organizers, rate, designer, new ObjectMapper());
        when(organizers.isActiveOrganizer(MEMBER)).thenReturn(true);
        when(designer.isEnabled()).thenReturn(true);
        when(rate.tryAcquireChat(eq(MEMBER), anyLong())).thenReturn(true);
    }

    private static SeatMapReading layout() {
        return new SeatMapReading(true, "", null, List.of(),
                List.of(new SeatMapReading.Section("SEATS", "1층", "A구역", "R석", 2, List.of(10, 12), List.of(1, 1),
                        "1", "TOP", "LTR", 0.1, 0.2, 0.4, 0.3, 0)),
                List.of());
    }

    private static SeatMapChatRequest ask(String... texts) {
        List<Turn> turns = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            turns.add(new Turn((texts.length - 1 - i) % 2 == 0 ? "user" : "assistant", texts[i]));
        }
        return new SeatMapChatRequest(turns, null, 0.025, null, null, null);
    }

    private void assertRejected(Long memberId, SeatMapChatRequest request, Reason reason) {
        assertThatThrownBy(() -> service.chat(memberId, request))
                .isInstanceOfSatisfying(SeatMapAnalysisException.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @Test
    void 주최사가_아니면_403이고_Claude를_부르지_않는다() {
        when(organizers.isActiveOrganizer(MEMBER)).thenReturn(false);

        assertRejected(MEMBER, ask("만들어 줘"), Reason.NOT_ORGANIZER);
        assertRejected(null, ask("만들어 줘"), Reason.NOT_ORGANIZER);
        verify(designer, never()).reply(any(), anyString(), anyString(), anyDouble());
    }

    @Test
    void 보낼_말이_없거나_마지막이_사용자_말이_아니면_400이고_횟수를_세지_않는다() {
        assertRejected(MEMBER, null, Reason.CHAT_INVALID);
        assertRejected(MEMBER, ask("   "), Reason.CHAT_INVALID);
        assertRejected(MEMBER, new SeatMapChatRequest(List.of(new Turn("user", "만들어 줘"), new Turn("assistant", "네")),
                null, 0.025, null, null, null), Reason.CHAT_INVALID);
        verify(rate, never()).tryAcquireChat(anyLong(), anyLong());
    }

    @Test
    void 시간당_횟수를_넘으면_429() {
        when(rate.tryAcquireChat(eq(MEMBER), anyLong())).thenReturn(false);

        assertRejected(MEMBER, ask("만들어 줘"), Reason.CHAT_RATE_LIMITED);
        verify(designer, never()).reply(any(), anyString(), anyString(), anyDouble());
    }

    @Test
    void Claude_호출이_실패하면_502() {
        when(designer.reply(any(), anyString(), anyString(), anyDouble())).thenReturn(Optional.empty());

        assertRejected(MEMBER, ask("만들어 줘"), Reason.CHAT_FAILED);
    }

    @Test
    void 배치도가_바뀌면_정규화한_배치도와_가격을_돌려준다() {
        when(designer.reply(any(), anyString(), anyString(), anyDouble())).thenReturn(Optional.of(
                new SeatMapChatReading("만들었어요.", true, layout(),
                        List.of(new SeatMapChatReading.GradePrice("R석", 99000), new SeatMapChatReading.GradePrice("", 1),
                                new SeatMapChatReading.GradePrice("S석", -5)),
                        List.of(new SeatMapChatReading.RowRise("2층", "A구역", 0.345), new SeatMapChatReading.RowRise("", "B구역", 9),
                                new SeatMapChatReading.RowRise("1층", " ", 0.3)),
                        List.of(new SeatMapChatReading.Tilt("2층", "A구역", 20, 400), new SeatMapChatReading.Tilt("", " ", 5, 5)))));

        var result = service.chat(MEMBER, ask("1층 A구역 만들어 줘"));

        assertThat(result.reply()).isEqualTo("만들었어요.");
        assertThat(result.layout().sections()).singleElement()
                .satisfies(s -> assertThat(s.rowSeats()).containsExactly(10, 12));
        assertThat(result.prices()).singleElement()
                .satisfies(p -> {
                    assertThat(p.gradeName()).isEqualTo("R석");
                    assertThat(p.price()).isEqualTo(99000);
                });
        assertThat(result.rises()).extracting(r -> r.floor() + "|" + r.name() + "|" + r.rowRise())
                .containsExactly("2층|A구역|0.35", "|B구역|2.0");
        assertThat(result.tilts()).extracting(t -> t.floor() + "|" + t.name() + "|" + t.rotation() + "|" + t.curve())
                .containsExactly("2층|A구역|20|180");
    }

    @Test
    void 바뀌지_않았으면_배치도는_null() {
        when(designer.reply(any(), anyString(), anyString(), anyDouble())).thenReturn(Optional.of(
                new SeatMapChatReading("몇 석이 필요하세요?", false, layout(), null, null, null)));

        var result = service.chat(MEMBER, ask("음"));

        assertThat(result.layout()).isNull();
        assertThat(result.prices()).isEmpty();
        assertThat(result.rises()).isEmpty();
        assertThat(result.tilts()).isEmpty();
    }

    @Test
    void 지금_배치도와_앞선_대화를_모델에_넘긴다() {
        when(designer.reply(any(), anyString(), anyString(), anyDouble())).thenReturn(Optional.of(
                new SeatMapChatReading("네", false, null, List.of(), List.of(), List.of())));
        SeatMapChatRequest request = new SeatMapChatRequest(
                List.of(new Turn("assistant", "안녕하세요"), new Turn("user", "A구역 만들어"), new Turn("assistant", "만들었어요"),
                        new Turn("system", "무시"), new Turn("user", "2열 더")),
                layout(), 9,
                List.of(new SeatMapChatRequest.RowRise("1층", "A구역", 0.4)), List.of("1층 A구역과 무대가 겹쳐요.", " "),
                List.of(new SeatMapChatRequest.Tilt("1층", "A구역", 15, 0), new SeatMapChatRequest.Tilt("1층", "B구역", 0, 0)));

        service.chat(MEMBER, request);

        verify(designer).reply(
                eq(List.of(new SeatMapDesigner.Turn(true, "A구역 만들어"), new SeatMapDesigner.Turn(false, "만들었어요"))),
                eq("2열 더"),
                argThat(json -> json.contains("\"name\":\"A구역\"") && json.contains("\"rowSeats\":[10,12]")
                        && json.contains("좌석 수(계산한 값): 전체 22석, 1층 22석 / 구역별: 1층 A구역 22석\n"
                                + "기울기·굴곡: 1층 A구역 rotation 15 curve 0 (적지 않은 구역은 0)\n")
                        && json.endsWith("열 단차: 1층 A구역 0.4 (적지 않은 구역은 0)\n[편집기가 찾은 문제]\n- 1층 A구역과 무대가 겹쳐요.")),
                eq(SeatMapChatService.MAX_SEAT_UNIT));
    }
}
