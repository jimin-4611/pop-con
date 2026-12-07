package com.popcon.search.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventFormats;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.service.EventService;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.search.repository.EventSearchEngine;
import com.popcon.search.repository.EventSearchEngine.SearchEngineException;
import com.popcon.search.repository.EventSearchEngine.SearchQueryRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * [S] 통합 검색. Elasticsearch(nori)로 행사 ID를 찾고, 카드 값은 MySQL에서 읽는다 (DB가 기준).
 * 엔진이 꺼져 있거나 아직 색인 전이거나 응답하지 않으면 기존 MySQL LIKE 검색(EventService.search)으로 처리한다.
 */
@Service
public class EventSearchService {

    private static final Logger log = LoggerFactory.getLogger(EventSearchService.class);

    public enum Engine { ELASTICSEARCH, MYSQL }

    /** highlights: 행사 ID → 하이라이트 표시 글자를 넣은 제목 (EventSearchEngine.HIGHLIGHT_START/END). ES 결과에만 있다 */
    public record Result(String query, Engine engine, PageResponse<EventCard> page, Map<Long, String> highlights) {
    }

    private final EventSearchEngine engine;
    private final EventIndexService indexService;
    private final SearchEventMapper searchEventMapper;
    private final EventService eventService;
    private final Clock clock;
    /** 엔진 호출이 실패한 뒤 이 시각(밀리초)까지는 바로 MySQL로 */
    private volatile long engineDownUntil;

    @Autowired
    public EventSearchService(EventSearchEngine engine, EventIndexService indexService,
                              SearchEventMapper searchEventMapper, EventService eventService) {
        this(engine, indexService, searchEventMapper, eventService, Clock.system(Policy.ZONE));
    }

    EventSearchService(EventSearchEngine engine, EventIndexService indexService, SearchEventMapper searchEventMapper,
                       EventService eventService, Clock clock) {
        this.engine = engine;
        this.indexService = indexService;
        this.searchEventMapper = searchEventMapper;
        this.eventService = eventService;
        this.clock = clock;
    }

    /**
     * @param keyword  검색어. 비어 있으면 카테고리 조건만으로 MySQL 목록
     * @param category null이면 전체
     */
    public Result search(String keyword, Category category, PageRequest page) {
        String k = SearchHistoryService.normalize(keyword);
        // 쿨다운을 먼저 본다. isReady()는 공유 색인 완료 표시를 엔진에 물을 수 있다
        if (k != null && clock.millis() >= engineDownUntil && indexService.isReady()) {
            try {
                return searchEngine(k, category, page);
            } catch (SearchQueryRejectedException e) {
                // 이 요청만 MySQL로 처리한다. 쿨다운을 걸면 요청 한 건으로 모든 사용자의 검색이 MySQL로 넘어간다
                log.warn("[S] 검색 엔진이 요청을 거부해 이번만 MySQL로 찾습니다: {}", e.getMessage());
            } catch (SearchEngineException e) {
                engineDownUntil = clock.millis() + Policy.SEARCH_ENGINE_COOLDOWN_SECONDS * 1000L;
                log.warn("[S] 검색 엔진 오류, MySQL 검색으로 대신합니다: {}", e.getMessage());
            }
        }
        return searchMysql(k, category, page);
    }

    private Result searchEngine(String keyword, Category category, PageRequest page) {
        LocalDate today = LocalDate.now(clock);
        String categoryCode = category == null ? null : category.name();
        if ((long) page.getOffset() + page.getSize() > EventSearchEngine.MAX_RESULT_WINDOW) {
            // 엔진이 거부하는 깊은 페이지는 빈 페이지로 답한다. 전체 건수만 받아 페이지 번호는 그대로 그린다
            long total = engine.search(new EventSearchEngine.Query(keyword, categoryCode, today, 0, 0)).total();
            return new Result(keyword, Engine.ELASTICSEARCH, new PageResponse<>(List.of(), total, page), Map.of());
        }
        EventSearchEngine.Hits hits = engine.search(new EventSearchEngine.Query(keyword,
                categoryCode, today, page.getOffset(), page.getSize()));
        Map<Long, String> highlights = new LinkedHashMap<>();
        List<Long> ids = new ArrayList<>(hits.hits().size());
        for (EventSearchEngine.Hit hit : hits.hits()) {
            ids.add(hit.eventId());
            if (hit.titleHighlight() != null) {
                highlights.put(hit.eventId(), hit.titleHighlight());
            }
        }
        List<EventCard> ordered = new ArrayList<>(ids.size());
        if (!ids.isEmpty()) {
            Map<Long, EventCard> byId = new HashMap<>();
            for (EventCard card : searchEventMapper.findCardsByIds(ids, today)) {
                byId.put(card.getEventId(), card);
            }
            for (Long id : ids) {
                EventCard card = byId.get(id);
                // 색인에는 있지만 DB에서 숨김·종료된 행사는 뺀다 (다음 색인 때 정리된다)
                if (card != null) {
                    card.setBadge(EventFormats.badge(card.getStartDate(), card.getEndDate(), today));
                    ordered.add(card);
                }
            }
        }
        highlights.keySet().retainAll(ordered.stream().map(EventCard::getEventId).toList());
        return new Result(keyword, Engine.ELASTICSEARCH, new PageResponse<>(ordered, hits.total(), page), highlights);
    }

    private Result searchMysql(String keyword, Category category, PageRequest page) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setKeyword(keyword);
        condition.setCategory(category);
        condition.setSort(EventSearchCondition.Sort.POPULAR);
        condition.setPage(page.getPage());
        condition.setSize(page.getSize());
        return new Result(keyword, Engine.MYSQL, eventService.search(condition), Map.of());
    }
}
