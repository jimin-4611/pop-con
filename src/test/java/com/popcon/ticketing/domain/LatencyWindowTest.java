package com.popcon.ticketing.domain;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-18] 응답 시간 창: 최근 몇 초의 p95를 구간 경계로 근사하고, 지난 초는 빠진다 */
class LatencyWindowTest {
    private static final long T0 = 1_000_000_000L;

    @Test
    void p95IsTheBucketBoundThatCoversNinetyFivePercent() {
        LatencyWindow window = new LatencyWindow(5);
        for (int i = 0; i < 95; i++) window.record(T0, 40);
        for (int i = 0; i < 5; i++) window.record(T0, 2_500);

        assertThat(window.summary(T0)).isEqualTo(new LatencyWindow.Summary(100, 50));

        window.record(T0, 2_500);
        assertThat(window.summary(T0).p95Millis()).isEqualTo(3_000);
    }

    @Test
    void oldSecondsLeaveTheWindow() {
        LatencyWindow window = new LatencyWindow(5);
        for (int i = 0; i < 10; i++) window.record(T0, 900);
        window.record(T0 + 3_000, 20);

        assertThat(window.summary(T0 + 4_000).requests()).isEqualTo(11);
        assertThat(window.summary(T0 + 5_500)).isEqualTo(new LatencyWindow.Summary(1, 25));
        assertThat(window.summary(T0 + 9_000).requests()).isZero();
    }

    @Test
    void reusedSlotStartsEmpty() {
        LatencyWindow window = new LatencyWindow(2);
        window.record(T0, 4_000);
        window.record(T0 + 3_000, 10);

        assertThat(window.summary(T0 + 3_000)).isEqualTo(new LatencyWindow.Summary(1, 10));
    }

    @Test
    void concurrentRecordsInTheSameSecondAreAllCounted() throws Exception {
        LatencyWindow window = new LatencyWindow(5);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        for (int t = 0; t < 8; t++) {
            pool.submit(() -> { for (int i = 0; i < 10_000; i++) window.record(T0 + 100, 30); });
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        assertThat(window.summary(T0 + 200).requests()).isEqualTo(80_000);
    }
}
