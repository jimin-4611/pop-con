package com.popcon.assistant.dto;

import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.service.EventAiSearchService;

import java.util.List;

/**
 * [S] AI 어시스턴트 답.
 * kind=SEARCH: aiApplied·summary·notice·filters·result. aiApplied=false면 AI 없이 질문 전체를 키워드로 찾은 결과다.
 * kind=HELP: answer·links. kind=OFF_TOPIC: 팝콘과 무관한 질문이라 아무것도 하지 않았다.
 */
public record AssistantChatResponse(String kind, String answer, List<Link> links,
                                    boolean aiApplied, String summary, String notice,
                                    EventAiSearchService.Filters filters,
                                    PageResponse<EventSummaryResponse> result) {

    /** key는 화면이 이동할 곳을 정하는 값 (AssistantLink 이름) */
    public record Link(String key, String label) {
    }
}
