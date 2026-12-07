package com.popcon.assistant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.assistant.ai.AssistantModel;
import com.popcon.assistant.ai.AssistantReply;
import com.popcon.assistant.ai.AssistantReply.Kind;
import com.popcon.assistant.domain.AssistantLink;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.ai.SearchIntent;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.service.EventAiSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] AI 어시스턴트 서비스 단위 테스트 (Claude 호출은 mock) */
class AssistantServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 1);
    private static final SearchIntent NO_SEARCH = new SearchIntent("", "", "", "", "", "", "", "", -1, "POPULAR", "");

    private AssistantModel model;
    private EventAiSearchService searchService;
    private ValueOperations<String, String> values;
    private AssistantService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        model = mock(AssistantModel.class);
        searchService = mock(EventAiSearchService.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment(anyString())).thenReturn(1L);
        service = new AssistantService(model, searchService, redis, new ObjectMapper());

        when(model.isEnabled()).thenReturn(true);
        when(searchService.today()).thenReturn(TODAY);
        when(searchService.search(any(), anyString(), anyInt(), anyInt())).thenAnswer(call -> {
            EventSearchCondition condition = new EventSearchCondition();
            return new EventAiSearchService.Result(call.getArgument(0) != null, null, null, null,
                    new PageResponse<>(List.of(), 0, condition), condition);
        });
    }

    private void modelReplies(AssistantReply reply) {
        when(model.reply(anyString(), eq(TODAY), any())).thenReturn(Optional.of(reply));
    }

    @Test
    void 이용_안내_질문에는_답과_허용된_이동_버튼만_준다() {
        modelReplies(new AssistantReply("HELP", "공연 시작 24시간 전까지 내 티켓에서 취소할 수 있어요.",
                List.of("MY_TICKETS", "https://evil.example", "MY_TICKETS", "LOGIN", "WISHLIST", "MAP"), NO_SEARCH));

        AssistantService.Answer answer = service.ask(7L, "ip", "예매 취소 어떻게 해요?", List.of(), 1, 12);

        assertThat(answer.kind()).isEqualTo(Kind.HELP);
        assertThat(answer.answer()).contains("24시간");
        assertThat(answer.links()).containsExactly(AssistantLink.MY_TICKETS, AssistantLink.LOGIN, AssistantLink.WISHLIST);
        assertThat(answer.search()).isNull();
        verify(searchService, never()).search(any(), anyString(), anyInt(), anyInt());
    }

    @Test
    void 관계자_전용_이동_버튼은_승인된_관계자에게만_남긴다() {
        modelReplies(new AssistantReply("HELP", "관계자 센터의 행사 등록에서 올려요.",
                List.of("PARTNER_CENTER", "EVENT_REGISTRATION", "SIGNUP"), NO_SEARCH));

        AssistantService.Answer answer = service.ask(7L, "ip", "행사는 어떻게 등록해요?", List.of(), 1, 12);

        assertThat(answer.visibleTo(false).links()).containsExactly(AssistantLink.SIGNUP);
        assertThat(answer.visibleTo(true).links())
                .containsExactly(AssistantLink.PARTNER_CENTER, AssistantLink.EVENT_REGISTRATION, AssistantLink.SIGNUP);
    }

    @Test
    void 행사_찾기_질문은_모델이_푼_조건으로_찾는다() {
        SearchIntent intent = new SearchIntent("POPUP", "", "", "", "", "부산", "", "", -1, "POPULAR", "부산 팝업");
        modelReplies(new AssistantReply("SEARCH", "", List.of(), intent));

        AssistantService.Answer answer = service.ask(null, "ip", "부산 팝업", List.of(), 1, 12);

        assertThat(answer.kind()).isEqualTo(Kind.SEARCH);
        assertThat(answer.search().aiApplied()).isTrue();
        verify(searchService).search(eq(intent), eq("부산 팝업"), eq(1), eq(12));
    }

    @Test
    void 무관한_질문이나_모르는_종류는_아무것도_찾지_않는다() {
        modelReplies(new AssistantReply("WRITE_CODE", "", List.of(), NO_SEARCH));

        AssistantService.Answer answer = service.ask(7L, "ip", "파이썬으로 정렬 코드 짜 줘", List.of(), 1, 12);

        assertThat(answer.kind()).isEqualTo(Kind.OFF_TOPIC);
        verify(searchService, never()).search(any(), anyString(), anyInt(), anyInt());
    }

    @Test
    void 안내_답이_비어_있으면_할_수_있는_일을_소개한다() {
        modelReplies(new AssistantReply("HELP", "  ", null, NO_SEARCH));

        AssistantService.Answer answer = service.ask(7L, "ip", "안녕", List.of(), 1, 12);

        assertThat(answer.answer()).contains("행사를 찾아");
        assertThat(answer.links()).isEmpty();
    }

    @Test
    void 낱자나_기호뿐인_입력은_모델을_부르지_않고_거른다() {
        for (String question : List.of("ㅋㅋㅋㅋ", "?!?!", "ㅠㅠ...", "😀😀")) {
            assertThat(service.ask(7L, "ip", question, List.of(), 1, 12).kind()).as(question).isEqualTo(Kind.OFF_TOPIC);
        }
        verify(model, never()).reply(anyString(), any(), any());
    }

    @Test
    void AI를_못_쓰면_질문_전체로_키워드_검색하고_시도_목록을_읽지_않는다() {
        when(model.isEnabled()).thenReturn(false);

        AssistantService.Answer answer = service.ask(7L, "ip", "침착맨 팝업", List.of(), 1, 12);

        assertThat(answer.kind()).isEqualTo(Kind.SEARCH);
        assertThat(answer.search().aiApplied()).isFalse();
        verify(searchService).search(isNull(), eq("침착맨 팝업"), eq(1), eq(12));
        verify(searchService, never()).sidoChoices(any());
    }

    /** 호출 제한을 셀 수 없으면 유료 모델을 제한 없이 부르지 않는다 (일반 키워드 검색으로 처리) */
    @Test
    void Redis_장애로_호출_제한을_확인하지_못하면_모델을_부르지_않는다() {
        when(values.increment(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        AssistantService.Answer answer = service.ask(7L, "ip", "예매 취소 어떻게 해요?", List.of(), 1, 12);

        assertThat(answer.search().aiApplied()).isFalse();
        verify(model, never()).reply(anyString(), any(), any());
    }

    @Test
    void 분당_호출_한도를_넘으면_막는다() {
        when(values.increment(anyString())).thenReturn((long) Policy.ASSISTANT_PER_MINUTE + 1);

        assertThatThrownBy(() -> service.ask(7L, "ip", "전시", List.of(), 1, 12))
                .isInstanceOf(AssistantService.TooManyRequestsException.class);
        verify(model, never()).reply(anyString(), any(), any());
    }

    @Test
    void 비회원은_하루_호출_한도를_넘으면_로그인을_권하며_막는다() {
        when(values.increment(startsWith("assistant:guest-day:"))).thenReturn((long) Policy.ASSISTANT_GUEST_PER_DAY + 1);

        assertThatThrownBy(() -> service.ask(null, "1.2.3.4", "전시", List.of(), 1, 12))
                .isInstanceOf(AssistantService.TooManyRequestsException.class)
                .hasMessageContaining("로그인");
    }

    @Test
    void 회원은_하루_한도를_세지_않는다() {
        modelReplies(new AssistantReply("HELP", "안내", List.of(), NO_SEARCH));

        service.ask(7L, "1.2.3.4", "전시", List.of(), 1, 12);

        verify(values, never()).increment(startsWith("assistant:guest-day:"));
        verify(values).increment(startsWith("assistant:rate:member:7:"));
    }

    @Test
    void 캐시에_있는_답은_모델을_부르지_않고_호출_수도_세지_않는다() throws Exception {
        AssistantReply cached = new AssistantReply("HELP", "캐시된 답", List.of("MY_TICKETS"), NO_SEARCH);
        when(values.get(startsWith("assistant:reply:"))).thenReturn(new ObjectMapper().writeValueAsString(cached));

        AssistantService.Answer answer = service.ask(null, "ip", "양도 언제까지 돼요?", List.of(), 1, 12);

        assertThat(answer.answer()).isEqualTo("캐시된 답");
        verify(model, never()).reply(anyString(), any(), any());
        verify(values, never()).increment(anyString());
    }

    @Test
    void 앞선_대화를_이번_질문과_함께_보낸다() {
        modelReplies(new AssistantReply("HELP", "안내", List.of(), NO_SEARCH));

        service.ask(7L, "ip", "그럼 양도는요?", List.of(
                new AssistantService.Turn(true, "취소는 언제까지 돼요?"),
                new AssistantService.Turn(false, "공연 시작 24시간 전까지예요.")), 1, 12);

        verify(model).reply(eq("[앞선 대화]\n사용자: 취소는 언제까지 돼요?\n팝콘: 공연 시작 24시간 전까지예요.\n\n[이번 질문]\n그럼 양도는요?"),
                eq(TODAY), any());
    }
}
