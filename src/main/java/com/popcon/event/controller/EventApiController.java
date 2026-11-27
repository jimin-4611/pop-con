package com.popcon.event.controller;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventDetailResponse;
import com.popcon.event.dto.EventDetailView;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.dto.RegionCount;
import com.popcon.event.service.EventAiSearchService;
import com.popcon.event.service.EventService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 행사 조회 JSON API (React 화면용). 비회원 공개.
 * C-01~C-05 탐색·검색·캘린더·지역·상세, 데이터는 D 파트 수집 결과(event 테이블).
 */
@RestController
@RequestMapping("/api")
public class EventApiController {

    private final EventService eventService;
    private final EventAiSearchService aiSearchService;

    public EventApiController(EventService eventService, EventAiSearchService aiSearchService) {
        this.eventService = eventService;
        this.aiSearchService = aiSearchService;
    }

    /**
     * [S] 자연어 검색 응답. offTopic=true면 행사 검색이 아닌 질문이라 검색하지 않았다.
     * 그 밖에 aiApplied=false면 AI 없이 질문 전체를 키워드로 검색한 결과다
     */
    public record AiSearchResponse(String query, boolean aiApplied, boolean offTopic, String summary, String notice,
                                   EventAiSearchService.Filters filters,
                                   PageResponse<EventSummaryResponse> result) {
    }

    /** 목록·검색. 진행 중이거나 예정인 행사만. size 최대는 PageRequest.MAX_SIZE */
    @GetMapping("/events")
    public PageResponse<EventSummaryResponse> list(
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "sido", required = false) String sido,
            @RequestParam(name = "sigungu", required = false) String sigungu,
            @RequestParam(name = "sort", required = false) String sort,
            @RequestParam(name = "dateFrom", required = false) LocalDate dateFrom,
            @RequestParam(name = "dateTo", required = false) LocalDate dateTo,
            @RequestParam(name = "maxPrice", required = false) Integer maxPrice,
            @RequestParam(name = "region", required = false) String region,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "size", defaultValue = "12") int size) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setCategory(Category.fromParam(category));
        condition.setKeyword(keyword);
        condition.setSidoCode(sido);
        condition.setSigunguCode(sigungu);
        condition.setSort(parseSort(sort));
        // [S] AI 대화 검색 화면에서 조건 칩을 뺄 때 쓰는 선택 조건
        condition.setDateFrom(dateFrom);
        condition.setDateTo(dateTo);
        condition.setMaxPrice(maxPrice == null || maxPrice < 0 ? null : maxPrice);
        condition.setAddressKeyword(region == null || region.length() > 20 ? null : region);
        condition.setPage(page);
        condition.setSize(size);

        PageResponse<EventCard> result = eventService.search(condition);
        return new PageResponse<>(toSummaries(result.getContent()), result.getTotalCount(), condition);
    }

    /**
     * [S] 자연어 검색. "이번 주말 성수에서 무료 전시" 같은 질문을 검색 조건으로 풀어 목록을 돌려준다.
     * TODO(확인 필요): 기능설계서에 없는 기능·경로. 팀 확인 후 기능 ID를 확정한다.
     */
    @GetMapping("/events/ai-search")
    public AiSearchResponse aiSearch(@RequestParam(name = "q") String q,
                                     @RequestParam(name = "prev", required = false) String prev,
                                     @RequestParam(name = "page", defaultValue = "1") int page,
                                     @RequestParam(name = "size", defaultValue = "12") int size,
                                     HttpServletRequest request) {
        String query = q == null ? "" : q.trim();
        if (query.isEmpty() || query.length() > Policy.AI_SEARCH_MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "검색어는 1~" + Policy.AI_SEARCH_MAX_QUERY_LENGTH + "자로 입력해 주세요.");
        }
        EventAiSearchService.Result found;
        try {
            String previous = prev == null || prev.isBlank() || prev.length() > Policy.AI_SEARCH_MAX_QUERY_LENGTH
                    ? null : prev.trim();
            found = aiSearchService.search(query, previous, request.getRemoteAddr(), page, size);
        } catch (EventAiSearchService.TooManyRequestsException e) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 검색해 주세요.");
        }
        PageResponse<EventSummaryResponse> result = new PageResponse<>(
                toSummaries(found.page().getContent()), found.page().getTotalCount(), found.condition());
        return new AiSearchResponse(query, found.aiApplied(), found.offTopic(), found.summary(), found.notice(),
                found.filters(), result);
    }

    /** 홈 배너·인기 순위: 진행 중·예정 행사 중 조회수 높은 순 */
    @GetMapping("/events/popular")
    public List<EventSummaryResponse> popular() {
        return toSummaries(eventService.findPopular());
    }

    /** 캘린더: 그 달과 기간이 겹치는 행사. month = yyyy-MM (없으면 이번 달) */
    @GetMapping("/events/calendar")
    public List<EventSummaryResponse> calendar(
            @RequestParam(name = "month", required = false) String month,
            @RequestParam(name = "category", required = false) String category) {
        YearMonth ym;
        try {
            ym = month == null ? YearMonth.from(eventService.today()) : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "month는 yyyy-MM 형식입니다.");
        }
        return toSummaries(eventService.findInMonth(ym, Category.fromParam(category)));
    }

    /** 상세. 조회수 +1. 공개 행사가 아니면 404 */
    @GetMapping("/events/{id}")
    public EventDetailResponse detail(@PathVariable("id") Long id) {
        EventDetailView view = eventService.findDetail(id);
        if (view == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return EventDetailResponse.from(view);
    }

    /** 지역 필터: 시·도 목록과 진행 중 행사 수 */
    @GetMapping("/regions")
    public List<RegionCount> sido() {
        return eventService.findSidoTabs();
    }

    /** 지역 필터: 시·군·구 목록과 진행 중 행사 수 */
    @GetMapping("/regions/{sidoCode}")
    public List<RegionCount> sigungu(@PathVariable("sidoCode") String sidoCode) {
        return eventService.findSigunguTabs(sidoCode);
    }

    private static List<EventSummaryResponse> toSummaries(List<EventCard> cards) {
        return cards.stream().map(EventSummaryResponse::from).toList();
    }

    private static EventSearchCondition.Sort parseSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return EventSearchCondition.Sort.LATEST;
        }
        try {
            return EventSearchCondition.Sort.valueOf(sort.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return EventSearchCondition.Sort.LATEST;
        }
    }
}
