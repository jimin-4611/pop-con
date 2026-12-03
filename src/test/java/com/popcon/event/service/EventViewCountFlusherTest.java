package com.popcon.event.service;

import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.event.mapper.RegionMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** [C-05] 조회수는 조회마다 UPDATE하지 않고 모았다가 행사별로 한 번에 더한다 */
class EventViewCountFlusherTest {
    private EventMapper eventMapper;
    private EventViewCounter counter;
    private EventService eventService;
    private EventViewCountFlusher flusher;

    @BeforeEach
    void setUp() {
        eventMapper = mock(EventMapper.class);
        counter = new EventViewCounter();
        eventService = new EventService(eventMapper, mock(RegionMapper.class), counter);
        flusher = new EventViewCountFlusher(counter, eventService);
    }

    @Test
    void 상세_조회는_조회수를_바로_쓰지_않고_모아서_행사별_한_번에_더한다() {
        when(eventMapper.findById(7L)).thenReturn(new Event());
        when(eventMapper.findById(3L)).thenReturn(new Event());

        for (int i = 0; i < 5; i++) eventService.findDetail(7L);
        eventService.findDetail(3L);
        verify(eventMapper, never()).addViewCount(any(), anyLong());

        flusher.flush();

        // 행사 ID 오름차순으로 한 번씩
        var order = inOrder(eventMapper);
        order.verify(eventMapper).addViewCount(3L, 1L);
        order.verify(eventMapper).addViewCount(7L, 5L);
    }

    @Test
    void 없는_행사와_반영할_것이_없을_때는_쓰지_않는다() {
        when(eventMapper.findById(9L)).thenReturn(null);

        assertThat(eventService.findDetail(9L)).isNull();
        flusher.flush();
        flusher.flush();

        verify(eventMapper, never()).addViewCount(any(), anyLong());
    }

    @Test
    void 반영한_조회수는_다시_더하지_않는다() {
        counter.record(7L);
        flusher.flush();
        flusher.flush();
        counter.record(7L);
        counter.record(7L);
        flusher.flushOnShutdown();

        var order = inOrder(eventMapper);
        order.verify(eventMapper).addViewCount(7L, 1L);
        order.verify(eventMapper).addViewCount(7L, 2L);
        verifyNoMoreInteractions(eventMapper);
    }

    @Test
    void 반영에_실패하면_잃지_않고_다음_주기에_다시_더한다() {
        counter.record(7L);
        counter.record(7L);
        counter.record(8L);
        doThrow(new IllegalStateException("DB 끊김")).when(eventMapper).addViewCount(7L, 2L);

        flusher.flush();
        verify(eventMapper).addViewCount(8L, 1L);

        counter.record(7L);
        flusher.flush();
        verify(eventMapper).addViewCount(7L, 3L);
    }

    @Test
    void 동시에_세어도_빠뜨리지_않는다() throws Exception {
        int threads = 8;
        int perThread = 5_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch done = new CountDownLatch(threads);
        long drained = 0;
        try {
            for (int t = 0; t < threads; t++) {
                pool.execute(() -> {
                    for (int i = 0; i < perThread; i++) counter.record(7L);
                    done.countDown();
                });
            }
            // 세는 중에 꺼내도 합은 같다
            while (!done.await(1, TimeUnit.MILLISECONDS)) {
                drained += counter.drain().getOrDefault(7L, 0L);
            }
            drained += counter.drain().getOrDefault(7L, 0L);
        } finally {
            pool.shutdownNow();
        }
        assertThat(drained).isEqualTo((long) threads * perThread);
    }
}
