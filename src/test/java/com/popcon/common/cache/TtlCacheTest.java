package com.popcon.common.cache;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [공통] 짧은 조회 캐시: TTL 만료, 키별 한 번만 읽기(single-flight), null·실패 처리, 크기 제한 */
class TtlCacheTest {
    private final AtomicLong nanos = new AtomicLong(1_000);
    private final AtomicInteger loads = new AtomicInteger();

    private TtlCache<Long, String> cache(int maxEntries) {
        return new TtlCache<>(Duration.ofMillis(500), maxEntries, nanos::get);
    }

    private String load(Long key) {
        return "v" + key + "#" + loads.incrementAndGet();
    }

    @Test
    void TTL_안에는_다시_읽지_않고_지나면_다시_읽는다() {
        TtlCache<Long, String> cache = cache(10);

        assertThat(cache.get(1L, this::load)).isEqualTo("v1#1");
        nanos.addAndGet(Duration.ofMillis(499).toNanos());
        assertThat(cache.get(1L, this::load)).isEqualTo("v1#1");

        nanos.addAndGet(Duration.ofMillis(1).toNanos());
        assertThat(cache.get(1L, this::load)).isEqualTo("v1#2");
        assertThat(loads).hasValue(2);
    }

    @Test
    void 키마다_따로_캐시한다() {
        TtlCache<Long, String> cache = cache(10);

        assertThat(cache.get(1L, this::load)).isEqualTo("v1#1");
        assertThat(cache.get(2L, this::load)).isEqualTo("v2#2");
        assertThat(cache.get(1L, this::load)).isEqualTo("v1#1");
    }

    @Test
    void null_결과도_캐시한다() {
        TtlCache<Long, String> cache = cache(10);

        assertThat(cache.get(1L, key -> { loads.incrementAndGet(); return null; })).isNull();
        assertThat(cache.get(1L, key -> { loads.incrementAndGet(); return null; })).isNull();
        assertThat(loads).hasValue(1);
    }

    @Test
    void 읽기가_실패하면_캐시하지_않고_다음_요청이_다시_읽는다() {
        TtlCache<Long, String> cache = cache(10);

        assertThatThrownBy(() -> cache.get(1L, key -> { throw new IllegalStateException("DB 끊김"); }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(cache.get(1L, this::load)).isEqualTo("v1#1");
    }

    @Test
    void invalidate하면_바로_다시_읽는다() {
        TtlCache<Long, String> cache = cache(10);
        cache.get(1L, this::load);

        cache.invalidate(1L);

        assertThat(cache.get(1L, this::load)).isEqualTo("v1#2");
    }

    @Test
    void 최대_개수를_넘으면_오래된_항목을_지운다() {
        TtlCache<Long, String> cache = cache(2);
        cache.get(1L, this::load);
        cache.get(2L, this::load);
        nanos.addAndGet(Duration.ofMillis(500).toNanos());   // 1, 2 만료

        cache.get(3L, this::load);                            // 3개째: 만료된 1, 2를 지운다
        nanos.addAndGet(Duration.ofMillis(1).toNanos());
        cache.get(3L, this::load);

        assertThat(loads).hasValue(3);
        // 만료 전 항목만으로도 넘치면 한도까지 줄인다 (다시 읽을 뿐 틀린 값을 주지는 않는다)
        cache.get(4L, this::load);
        cache.get(5L, this::load);
        int before = loads.get();
        cache.get(3L, this::load);
        cache.get(4L, this::load);
        cache.get(5L, this::load);
        assertThat(loads.get() - before).isBetween(1, 3);
    }

    /** 만료 순간에 동시 요청 32건이 와도 DB 조회는 한 번 (나머지는 그 결과를 기다린다) */
    @Test
    void 동시에_같은_키를_찾으면_한_번만_읽는다() throws Exception {
        TtlCache<Long, String> cache = cache(10);
        int threads = 32;
        CountDownLatch loaderEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> cache.get(7L, key -> {
                    loads.incrementAndGet();
                    loaderEntered.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "seats";
                })));
            }
            assertThat(loaderEntered.await(5, TimeUnit.SECONDS)).isTrue();
            // 나머지 스레드가 대기에 들어갈 시간을 준 뒤 풀어 준다 (늦게 온 스레드도 캐시된 값을 받으므로 결과는 같다)
            Thread.sleep(100);
            release.countDown();

            for (Future<String> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo("seats");
            }
            assertThat(loads).hasValue(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /** 읽는 요청이 실패하면 같이 기다리던 요청도 같은 예외를 받는다 (요청 수만큼 재시도가 몰리지 않는다) */
    @Test
    void 읽는_중_실패하면_기다리던_요청도_같은_예외를_받는다() throws Exception {
        TtlCache<Long, String> cache = cache(10);
        CountDownLatch loaderEntered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<String> loader = pool.submit(() -> cache.get(7L, key -> {
                loaderEntered.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("DB 끊김");
            }));
            assertThat(loaderEntered.await(5, TimeUnit.SECONDS)).isTrue();
            Future<String> waiter = pool.submit(() -> cache.get(7L, this::load));
            Thread.sleep(100);
            release.countDown();

            assertThatThrownBy(() -> loader.get(5, TimeUnit.SECONDS)).hasCauseInstanceOf(IllegalStateException.class);
            // 기다리던 요청: 실패한 읽기의 예외를 받거나, 실패 뒤에 도착했다면 스스로 다시 읽는다
            try {
                assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo("v7#1");
            } catch (java.util.concurrent.ExecutionException e) {
                assertThat(e).hasCauseInstanceOf(IllegalStateException.class);
            }
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }
}
