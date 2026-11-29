package com.popcon.search.service;

import com.popcon.common.constant.Policy;
import com.popcon.search.domain.EventSearchDocument;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.dto.EventTagRow;
import com.popcon.search.dto.SearchIndexRetry;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] MySQL → Elasticsearch 색인 동기화 */
class EventIndexServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);

    private SearchEventMapper eventMapper;
    private SearchIndexRetryMapper retryMapper;
    private EventSearchEngine engine;
    private EventIndexService service;

    @BeforeEach
    void setUp() {
        eventMapper = mock(SearchEventMapper.class);
        retryMapper = mock(SearchIndexRetryMapper.class);
        engine = mock(EventSearchEngine.class);
        service = new EventIndexService(eventMapper, retryMapper, engine, true, CLOCK);
        when(eventMapper.findTags(anyList())).thenReturn(List.of());
    }

    @Test
    void 전체_색인은_ID_순서로_나눠_넣고_이번에_안_넣은_문서를_지운_뒤_검색을_켠다() {
        List<EventIndexRow> firstBatch = LongStream.rangeClosed(1, EventIndexService.BATCH_SIZE)
                .mapToObj(id -> row(id, true)).toList();
        when(eventMapper.findVisibleIndexRows(0L, EventIndexService.BATCH_SIZE)).thenReturn(firstBatch);
        when(eventMapper.findVisibleIndexRows(EventIndexService.BATCH_SIZE, EventIndexService.BATCH_SIZE))
                .thenReturn(List.of(row(9999L, true)));
        when(eventMapper.findTags(List.of(9999L))).thenReturn(List.of(new EventTagRow(9999L, "뮤지컬")));
        assertThat(service.isReady()).isFalse();

        int count = service.fullSync();

        assertThat(count).isEqualTo(EventIndexService.BATCH_SIZE + 1);
        verify(engine).ensureIndex();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EventSearchDocument>> docs = ArgumentCaptor.forClass(List.class);
        verify(engine, times(2)).upsert(docs.capture());
        EventSearchDocument last = docs.getAllValues().get(1).get(0);
        assertThat(last.tags()).containsExactly("뮤지컬");
        assertThat(last.categoryLabel()).isEqualTo("공연");
        verify(engine).deleteNotSyncedSince(CLOCK.millis());
        assertThat(service.isReady()).isTrue();
    }

    @Test
    void 전체_색인_전에는_변경분_색인을_하지_않고_후에는_숨긴_행사를_지운다() {
        assertThat(service.deltaSync()).isZero();
        verify(eventMapper, never()).findChangedIndexRows(any(), anyLong(), anyInt());

        when(eventMapper.findVisibleIndexRows(anyLong(), anyInt())).thenReturn(List.of());
        service.fullSync();
        when(eventMapper.findChangedIndexRows(any(), anyLong(), anyInt()))
                .thenReturn(List.of(row(1L, true), row(2L, false)));

        assertThat(service.deltaSync()).isEqualTo(2);
        verify(engine).delete(2L);
        verify(engine).upsert(anyList());
        // 시작점은 전체 색인 시각보다 겹치는 시간만큼 앞
        verify(eventMapper).findChangedIndexRows(eq(NOW.minusSeconds(EventIndexService.DELTA_OVERLAP_SECONDS)),
                eq(0L), eq(EventIndexService.BATCH_SIZE));
    }

    @Test
    void 한_건_색인이_실패하면_재시도_대기열에_남긴다() {
        when(eventMapper.findIndexRow(7L)).thenReturn(row(7L, true));
        doThrow(new SearchEngineException("down", null)).when(engine).upsert(anyList());
        when(retryMapper.updatePending(eq(7L), anyString(), anyString())).thenReturn(0);

        assertThat(service.reindex(7L)).isFalse();

        verify(retryMapper).insert(7L, EventIndexService.ACTION_UPSERT, "down",
                NOW.plusSeconds(Policy.SEARCH_INDEX_RETRY_BASE_SECONDS));
    }

    @Test
    void 보이지_않는_행사는_색인에서_지우고_이미_대기_중이면_그_줄을_갱신한다() {
        when(eventMapper.findIndexRow(8L)).thenReturn(row(8L, false));
        doThrow(new SearchEngineException("down", null)).when(engine).delete(8L);
        when(retryMapper.updatePending(8L, EventIndexService.ACTION_DELETE, "down")).thenReturn(1);

        assertThat(service.reindex(8L)).isFalse();

        verify(retryMapper, never()).insert(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void 재시도는_성공하면_DONE_실패하면_늦춰서_다시_한도를_넘으면_FAILED() {
        when(retryMapper.findDue(any(), anyInt())).thenReturn(List.of(
                new SearchIndexRetry(1L, 10L, "UPSERT", 1),
                new SearchIndexRetry(2L, 11L, "UPSERT", Policy.SEARCH_INDEX_MAX_RETRY - 1),
                new SearchIndexRetry(3L, 12L, "UPSERT", 1)));
        when(eventMapper.findIndexRow(10L)).thenReturn(row(10L, true));
        when(eventMapper.findIndexRow(11L)).thenReturn(row(11L, false));
        doThrow(new SearchEngineException("down again", null)).when(engine).delete(11L);

        assertThat(service.processRetries()).isEqualTo(1);

        verify(retryMapper).markDone(1L);
        verify(retryMapper).markFailed(eq(2L), eq("FAILED"), eq("down again"), any());
        // 엔진이 실패하면 나머지(3)는 다음 차례로
        verify(eventMapper, never()).findIndexRow(12L);
    }

    @Test
    void 꺼져_있으면_아무것도_하지_않는다() {
        EventIndexService off = new EventIndexService(eventMapper, retryMapper, engine, false, CLOCK);
        assertThat(off.fullSync()).isZero();
        assertThat(off.reindex(1L)).isFalse();
        assertThat(off.isReady()).isFalse();
        verify(engine, never()).ensureIndex();
    }

    @Test
    void 엔진_오류는_그대로_올려_스케줄러가_검색을_끄게_한다() {
        doThrow(new SearchEngineException("down", null)).when(engine).ensureIndex();
        assertThatThrownBy(service::fullSync).isInstanceOf(SearchEngineException.class);
        assertThat(service.isReady()).isFalse();
    }

    private static EventIndexRow row(long id, boolean visible) {
        return new EventIndexRow(id, "행사 " + id, "PERFORMANCE", "뮤지컬", "SEAT",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "샤롯데씨어터", "서울 송파구",
                "주최 " + id, visible, NOW.minusMinutes(1));
    }
}
