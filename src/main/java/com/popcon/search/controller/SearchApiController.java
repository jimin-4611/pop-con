package com.popcon.search.controller;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.controller.EventQueryParams;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.search.dto.SearchHistoryRow;
import com.popcon.search.service.EventSearchService;
import com.popcon.search.service.SearchHistoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * [S] 통합 검색 API.
 * <ul>
 *   <li>GET /api/events/search: 비회원 공개 (SecurityConfig의 GET /api/events/** 규칙).
 *       로그인 회원이 save=true로 검색하면(엔터·추천 검색어 누름) 최근 검색어에 저장한다. 입력 중 자동 검색은 저장하지 않는다</li>
 *   <li>/api/my/search-history: 로그인 회원 (SecurityConfig anyRequest().authenticated())</li>
 * </ul>
 * TODO(확인 필요): 기능설계서의 검색 기능 ID·경로와 맞출 것.
 */
@RestController
public class SearchApiController {

    private static final Logger log = LoggerFactory.getLogger(SearchApiController.class);

    private final EventSearchService searchService;
    private final SearchHistoryService historyService;

    public SearchApiController(EventSearchService searchService, SearchHistoryService historyService) {
        this.searchService = searchService;
        this.historyService = historyService;
    }

    /**
     * @param engine     ELASTICSEARCH 또는 MYSQL (엔진이 꺼져 있어 MySQL로 찾은 결과)
     * @param highlights 행사 ID → 검색어 부분을 U+E000 ~ U+E001로 감싼 제목. HTML이 아니므로 화면은 글자로만 그린다
     */
    public record SearchResponse(String query, String engine, PageResponse<EventSummaryResponse> result,
                                 Map<Long, String> highlights) {
    }

    @GetMapping("/api/events/search")
    public SearchResponse search(@RequestParam(name = "q", required = false) String q,
                                 @RequestParam(name = "category", required = false) String category,
                                 @RequestParam(name = "page", defaultValue = "1") int page,
                                 @RequestParam(name = "size", defaultValue = "12") int size,
                                 @RequestParam(name = "save", defaultValue = "false") boolean save,
                                 @AuthenticationPrincipal LoginMember member) {
        if (q != null && q.trim().length() > Policy.SEARCH_MAX_KEYWORD_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "검색어는 " + Policy.SEARCH_MAX_KEYWORD_LENGTH + "자까지 입력할 수 있어요.");
        }
        PageRequest request = new PageRequest(page, size);
        EventSearchService.Result found = searchService.search(q, EventQueryParams.category(category), request);

        // 첫 페이지 검색만 기록한다 (페이지 넘김은 같은 검색). 기록 실패는 검색 결과에 영향을 주지 않는다
        if (save && member != null && found.query() != null && request.getPage() == 1) {
            try {
                historyService.record(member.getMemberId(), found.query());
            } catch (RuntimeException e) {
                log.warn("[S] 최근 검색어 저장 실패: {}", e.getMessage());
            }
        }
        var cards = found.page();
        return new SearchResponse(found.query(), found.engine().name(),
                new PageResponse<>(cards.getContent().stream().map(EventSummaryResponse::from).toList(),
                        cards.getTotalCount(), request),
                found.highlights());
    }

    @GetMapping("/api/my/search-history")
    public List<SearchHistoryRow> history(@AuthenticationPrincipal LoginMember member) {
        return historyService.recent(requireLogin(member));
    }

    @DeleteMapping("/api/my/search-history/{historyId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal LoginMember member,
                                       @PathVariable("historyId") long historyId) {
        return historyService.delete(requireLogin(member), historyId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @DeleteMapping("/api/my/search-history")
    public ResponseEntity<Void> clear(@AuthenticationPrincipal LoginMember member) {
        historyService.clear(requireLogin(member));
        return ResponseEntity.noContent().build();
    }

    private static long requireLogin(LoginMember member) {
        if (member == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return member.getMemberId();
    }
}
