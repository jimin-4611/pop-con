package com.popcon.assistant.controller;

import com.popcon.assistant.dto.AssistantChatRequest;
import com.popcon.assistant.dto.AssistantChatResponse;
import com.popcon.assistant.service.AssistantService;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.service.EventAiSearchService;
import com.popcon.member.security.LoginMember;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;

/**
 * [S] AI 어시스턴트: 행사 찾기와 사이트 이용 안내를 한 대화창에서 한다. 비회원도 쓴다 (호출 수 제한은 서비스가 센다).
 * TODO(확인 필요): 기능설계서에 없는 기능·경로. 팀 확인 후 기능 ID를 확정한다.
 */
@RestController
@RequestMapping("/api/assistant")
public class AssistantApiController {

    private static final int DEFAULT_RESULT_SIZE = 12;

    private final AssistantService assistantService;

    public AssistantApiController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @PostMapping("/chat")
    public AssistantChatResponse chat(@AuthenticationPrincipal LoginMember member,
                                      @RequestBody AssistantChatRequest body,
                                      HttpServletRequest request) {
        String question = body.question() == null ? "" : body.question().trim();
        if (question.isEmpty() || question.length() > Policy.ASSISTANT_MAX_QUESTION_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "질문은 1~" + Policy.ASSISTANT_MAX_QUESTION_LENGTH + "자로 입력해 주세요.");
        }
        int size = body.size() == null ? DEFAULT_RESULT_SIZE : body.size();
        AssistantService.Answer answer;
        try {
            answer = assistantService.ask(member == null ? null : member.getMemberId(), request.getRemoteAddr(),
                    question, recentHistory(body.history()), 1, size);
        } catch (AssistantService.TooManyRequestsException e) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        }
        return toResponse(answer.visibleTo(isPartner(member)));
    }

    private static boolean isPartner(LoginMember member) {
        return member != null && member.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_PARTNER".equals(authority.getAuthority()));
    }

    /** 화면이 보낸 앞선 대화에서 최근 몇 마디만, 한 마디도 정해진 길이까지만 쓴다 */
    private static List<AssistantService.Turn> recentHistory(List<AssistantChatRequest.Turn> history) {
        if (history == null) {
            return List.of();
        }
        List<AssistantService.Turn> turns = history.stream()
                .filter(Objects::nonNull)
                .filter(turn -> turn.text() != null && !turn.text().isBlank())
                .map(turn -> new AssistantService.Turn(turn.fromUser(), truncate(turn.text().strip())))
                .toList();
        return turns.subList(Math.max(0, turns.size() - Policy.ASSISTANT_HISTORY_TURNS), turns.size());
    }

    private static String truncate(String text) {
        return text.length() <= Policy.ASSISTANT_HISTORY_TEXT_MAX_LENGTH
                ? text : text.substring(0, Policy.ASSISTANT_HISTORY_TEXT_MAX_LENGTH);
    }

    private static AssistantChatResponse toResponse(AssistantService.Answer answer) {
        List<AssistantChatResponse.Link> links = answer.links().stream()
                .map(link -> new AssistantChatResponse.Link(link.name(), link.getLabel()))
                .toList();
        EventAiSearchService.Result found = answer.search();
        if (found == null) {
            return new AssistantChatResponse(answer.kind().name(), answer.answer(), links, false, null, null, null, null);
        }
        PageResponse<EventSummaryResponse> result = new PageResponse<>(
                found.page().getContent().stream().map(EventSummaryResponse::from).toList(),
                found.page().getTotalCount(), found.condition());
        return new AssistantChatResponse(answer.kind().name(), null, links, found.aiApplied(), found.summary(),
                found.notice(), found.filters(), result);
    }
}
