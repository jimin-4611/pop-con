package com.popcon.search.service;

import com.popcon.common.lock.SchedulerLock;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.search.mapper.SearchIndexRetryMapper;
import com.popcon.search.repository.EventSearchEngine;
import com.popcon.search.repository.EventSearchEngine.SearchEngineException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] 색인 주기 작업: 락을 잡은 서버만 색인하고, 나머지 서버는 공유 색인으로 검색한다 */
class EventIndexSchedulerTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final long SIX_HOURS = 21_600_000L;

    private SearchEventMapper eventMapper;
    private EventSearchEngine engine;
    private EventIndexService indexService;

    @BeforeEach
    void setUp() {
        eventMapper = mock(SearchEventMapper.class);
        engine = mock(EventSearchEngine.class);
        indexService = new EventIndexService(eventMapper, mock(SearchIndexRetryMapper.class), engine, true, CLOCK);
        when(eventMapper.findVisibleIndexRows(anyLong(), anyInt())).thenReturn(List.of());
        when(eventMapper.findChangedIndexRows(any(), anyLong(), anyInt())).thenReturn(List.of());
        when(eventMapper.findTags(anyList())).thenReturn(List.of());
    }

    @Test
    void 락을_잡은_서버는_처음에_전체_색인하고_그_뒤로는_변경분만_한다() {
        EventIndexScheduler leader = new EventIndexScheduler(indexService, SchedulerLock.noop(), SIX_HOURS);

        leader.sync();
        verify(engine).ensureIndex();
        verify(engine).markFullSynced(CLOCK.millis());
        assertThat(indexService.isReady()).isTrue();

        leader.sync();
        verify(engine, times(1)).ensureIndex();
        verify(eventMapper).findChangedIndexRows(any(), anyLong(), anyInt());
    }

    @Test
    void 락을_못_잡는_서버는_색인하지_않지만_다른_서버가_만든_색인으로_검색한다() {
        // Redis가 죽어 있을 때도 tryRun은 false를 돌려준다 (SchedulerLock)
        SchedulerLock lockedOut = mock(SchedulerLock.class);
        when(lockedOut.tryRunRenewing(anyString(), any(), any())).thenReturn(false);
        EventIndexScheduler follower = new EventIndexScheduler(indexService, lockedOut, SIX_HOURS);
        when(engine.isFullSynced()).thenReturn(true);

        follower.sync();

        verify(engine, never()).ensureIndex();
        verify(eventMapper, never()).findChangedIndexRows(any(), anyLong(), anyInt());
        assertThat(indexService.isReady()).isTrue();
    }

    @Test
    void 다른_서버가_색인한_뒤_처음_락을_잡으면_변경분이_아니라_전체_색인부터_한다() {
        when(engine.isFullSynced()).thenReturn(true);
        assertThat(indexService.isReady()).isTrue();
        // 직전 전체 색인 시각과 상관없이 이 서버에는 변경분 시작점이 없다
        EventIndexScheduler scheduler = new EventIndexScheduler(indexService, SchedulerLock.noop(), Long.MAX_VALUE);

        scheduler.sync();

        verify(engine).ensureIndex();
        verify(eventMapper).findVisibleIndexRows(0L, EventIndexService.BATCH_SIZE);
        verify(eventMapper, never()).findChangedIndexRows(any(), anyLong(), anyInt());
        assertThat(indexService.needsFullSync()).isFalse();
    }

    @Test
    void 색인_중_엔진_오류면_검색을_끄고_엔진이_응답하면_공유_표시로_다시_켜진다() {
        EventSearchServiceTest.MutableClock clock = new EventSearchServiceTest.MutableClock(CLOCK.instant());
        EventIndexService node = new EventIndexService(eventMapper, mock(SearchIndexRetryMapper.class), engine,
                true, clock);
        EventIndexScheduler leader = new EventIndexScheduler(node, SchedulerLock.noop(), SIX_HOURS);
        leader.sync();
        assertThat(node.isReady()).isTrue();

        when(eventMapper.findChangedIndexRows(any(), anyLong(), anyInt())).thenReturn(List.of(visibleRow()));
        doThrow(new SearchEngineException("down", null)).when(engine).upsert(anyList());
        when(engine.isFullSynced()).thenThrow(new SearchEngineException("down", null)).thenReturn(true);
        leader.sync();

        assertThat(node.isReady()).isFalse();
        assertThat(node.needsFullSync()).isTrue();

        // 엔진이 다시 응답하면 다음 확인 때 기존 색인으로 검색하고, 색인은 다음 차례에 전체 색인부터 한다
        clock.advanceSeconds(EventIndexService.SHARED_READY_CHECK_MILLIS / 1000);
        assertThat(node.isReady()).isTrue();
        assertThat(node.needsFullSync()).isTrue();
    }

    @Test
    void 전체_색인_중_락을_잃으면_정리하지_않고_다음_차례에_전체_색인을_다시_한다() {
        // ES-7: 락 TTL이 지나 다른 서버가 잡았으면 Lease.renew()가 false
        SchedulerLock lostMidway = mock(SchedulerLock.class);
        java.util.Iterator<Boolean> renewals = List.of(false, true, true).iterator();
        when(lostMidway.tryRunRenewing(anyString(), any(), any())).thenAnswer(invocation -> {
            java.util.function.Consumer<SchedulerLock.Lease> action = invocation.getArgument(2);
            action.accept(renewals::next);
            return true;
        });
        when(eventMapper.findVisibleIndexRows(anyLong(), anyInt())).thenReturn(List.of(visibleRow()));
        EventIndexScheduler scheduler = new EventIndexScheduler(indexService, lostMidway, SIX_HOURS);

        scheduler.sync();

        verify(engine, never()).upsert(anyList());
        verify(engine, never()).deleteNotSyncedSince(anyLong());
        assertThat(indexService.needsFullSync()).isTrue();

        scheduler.sync();

        verify(engine).deleteNotSyncedSince(CLOCK.millis());
        verify(engine).markFullSynced(CLOCK.millis());
        assertThat(indexService.needsFullSync()).isFalse();
        verify(lostMidway, times(2)).tryRunRenewing(anyString(), any(), any());
    }

    private static EventIndexRow visibleRow() {
        LocalDateTime now = LocalDateTime.now(CLOCK);
        return new EventIndexRow(1L, "행사 1", "PERFORMANCE", "뮤지컬", "SEAT",
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), "샤롯데씨어터", "서울 송파구",
                "주최 1", true, now.minusMinutes(1));
    }
}
