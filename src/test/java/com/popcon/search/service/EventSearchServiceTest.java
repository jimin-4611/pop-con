package com.popcon.search.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.service.EventService;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.search.mapper.SearchIndexRetryMapper;
import com.popcon.search.repository.EventSearchEngine;
import com.popcon.search.repository.EventSearchEngine.SearchEngineException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] 통합 검색: Elasticsearch 우선, 실패·색인 전이면 MySQL 검색으로 대신 */
class EventSearchServiceTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private EventSearchEngine engine;
    private EventIndexService indexService;
    private SearchEventMapper mapper;
    private EventService eventService;
    private MutableClock clock;
    private EventSearchService service;

    @BeforeEach
    void setUp() {
        engine = mock(EventSearchEngine.class);
        indexService = mock(EventIndexService.class);
        mapper = mock(SearchEventMapper.class);
        eventService = mock(EventService.class);
        clock = new MutableClock(Instant.parse("2026-11-29T03:00:00Z"));
        service = new EventSearchService(engine, indexService, mapper, eventService, clock);
        when(eventService.search(any())).thenAnswer(inv -> {
            EventSearchCondition c = inv.getArgument(0);
            return new PageResponse<>(List.of(card(99L)), 1, c);
        });
    }

    @Test
    void 엔진_결과_순서대로_DB_카드를_돌려주고_DB에서_빠진_행사는_뺀다() {
        when(indexService.isReady()).thenReturn(true);
        when(engine.search(any())).thenReturn(new EventSearchEngine.Hits(3, List.of(
                new EventSearchEngine.Hit(3L, "지킬앤하이드"),
                new EventSearchEngine.Hit(1L, null),
                new EventSearchEngine.Hit(2L, "숨김행사"))));
        // DB에는 1, 3만 남아 있다 (2는 숨김)
        when(mapper.findCardsByIds(anyList(), any())).thenReturn(List.of(card(1L), card(3L)));

        EventSearchService.Result result = service.search("  지킬  ", Category.PERFORMANCE, new PageRequest(1, 12));

        assertThat(result.engine()).isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
        assertThat(result.query()).isEqualTo("지킬");
        assertThat(result.page().getContent()).extracting(EventCard::getEventId).containsExactly(3L, 1L);
        assertThat(result.highlights()).containsOnlyKeys(3L);
        assertThat(result.page().getContent().get(0).getBadge()).isNotNull();

        ArgumentCaptor<EventSearchEngine.Query> query = ArgumentCaptor.forClass(EventSearchEngine.Query.class);
        verify(engine).search(query.capture());
        assertThat(query.getValue().category()).isEqualTo("PERFORMANCE");
        assertThat(query.getValue().today()).isEqualTo(LocalDate.of(2026, 11, 29));
        verify(eventService, never()).search(any());
    }

    @Test
    void 엔진이_실패하면_MySQL로_찾고_잠시_엔진을_부르지_않는다() {
        when(indexService.isReady()).thenReturn(true);
        when(engine.search(any())).thenThrow(new SearchEngineException("connection refused", null));

        EventSearchService.Result first = service.search("모네", null, new PageRequest(1, 12));
        EventSearchService.Result second = service.search("모네", null, new PageRequest(1, 12));

        assertThat(first.engine()).isEqualTo(EventSearchService.Engine.MYSQL);
        assertThat(second.engine()).isEqualTo(EventSearchService.Engine.MYSQL);
        verify(engine, times(1)).search(any());

        ArgumentCaptor<EventSearchCondition> condition = ArgumentCaptor.forClass(EventSearchCondition.class);
        verify(eventService, times(2)).search(condition.capture());
        assertThat(condition.getValue().getKeyword()).isEqualTo("모네");

        // 대기 시간이 지나면 다시 엔진을 쓴다
        clock.advanceSeconds(31);
        service.search("모네", null, new PageRequest(1, 12));
        verify(engine, times(2)).search(any());
    }

    @Test
    void 엔진이_받지_않는_깊은_페이지는_빈_페이지로_답하고_엔진을_계속_쓴다() {
        when(indexService.isReady()).thenReturn(true);
        when(engine.search(any())).thenReturn(new EventSearchEngine.Hits(12_345, List.of()));

        EventSearchService.Result deep = service.search("모네", null, new PageRequest(200, 60));

        assertThat(deep.engine()).isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
        assertThat(deep.page().getContent()).isEmpty();
        assertThat(deep.page().getTotalCount()).isEqualTo(12_345);
        ArgumentCaptor<EventSearchEngine.Query> query = ArgumentCaptor.forClass(EventSearchEngine.Query.class);
        verify(engine).search(query.capture());
        assertThat(query.getValue().size()).isZero();
        verify(eventService, never()).search(any());

        assertThat(service.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
    }

    @Test
    void 엔진이_요청_하나를_거부해도_다른_검색은_계속_엔진을_쓴다() {
        when(indexService.isReady()).thenReturn(true);
        when(engine.search(any()))
                .thenThrow(new EventSearchEngine.SearchQueryRejectedException("400", null))
                .thenReturn(new EventSearchEngine.Hits(0, List.of()));

        assertThat(service.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);
        assertThat(service.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
        verify(engine, times(2)).search(any());
    }

    @Test
    void 색인_전이거나_검색어가_없으면_MySQL() {
        when(indexService.isReady()).thenReturn(false);
        assertThat(service.search("루피", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);

        when(indexService.isReady()).thenReturn(true);
        EventSearchService.Result blank = service.search("   ", Category.POPUP, new PageRequest(1, 12));
        assertThat(blank.engine()).isEqualTo(EventSearchService.Engine.MYSQL);
        assertThat(blank.query()).isNull();
        verify(engine, never()).search(any());
    }

    @Test
    void 전체_색인을_안_한_서버도_공유_색인_표시가_있으면_엔진으로_찾는다() {
        EventSearchService follower = followerNode();
        when(engine.isFullSynced()).thenReturn(true);
        when(engine.search(any())).thenReturn(new EventSearchEngine.Hits(1, List.of(
                new EventSearchEngine.Hit(1L, "모네"))));
        when(mapper.findCardsByIds(anyList(), any())).thenReturn(List.of(card(1L)));

        EventSearchService.Result result = follower.search("모네", null, new PageRequest(1, 12));

        assertThat(result.engine()).isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
        assertThat(result.highlights()).containsOnlyKeys(1L);
        verify(engine, never()).ensureIndex();
        verify(eventService, never()).search(any());
    }

    @Test
    void 공유_색인_표시가_없으면_MySQL로_찾는다() {
        EventSearchService follower = followerNode();
        when(engine.isFullSynced()).thenReturn(false);

        assertThat(follower.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);
        verify(engine, never()).search(any());
    }

    @Test
    void 공유_색인을_쓰는_서버도_엔진이_실패하면_MySQL로_가고_엔진이_응답하면_돌아온다() {
        EventSearchService follower = followerNode();
        when(engine.isFullSynced()).thenReturn(true);
        when(engine.search(any()))
                .thenThrow(new SearchEngineException("connection refused", null))
                .thenReturn(new EventSearchEngine.Hits(0, List.of()));

        assertThat(follower.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);
        // 쿨다운 동안에는 엔진에 표시도 묻지 않는다
        assertThat(follower.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.MYSQL);
        verify(engine, times(1)).isFullSynced();
        verify(engine, times(1)).search(any());

        clock.advanceSeconds(31);
        assertThat(follower.search("모네", null, new PageRequest(1, 12)).engine())
                .isEqualTo(EventSearchService.Engine.ELASTICSEARCH);
    }

    /** 색인 락을 잡지 못해 전체 색인을 한 번도 하지 않은 서버 */
    private EventSearchService followerNode() {
        EventIndexService followerIndex = new EventIndexService(mapper, mock(SearchIndexRetryMapper.class), engine,
                true, clock);
        return new EventSearchService(engine, followerIndex, mapper, eventService, clock);
    }

    private static EventCard card(long id) {
        EventCard card = new EventCard();
        card.setEventId(id);
        card.setTitle("행사 " + id);
        card.setStartDate(LocalDate.of(2026, 11, 1));
        card.setEndDate(LocalDate.of(2026, 12, 31));
        return card;
    }

    /** 테스트용 시계 */
    static class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return SEOUL;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
