package com.popcon.ticketing.domain;

import java.util.concurrent.atomic.AtomicLongArray;

/**
 * [T-18] 최근 몇 초 동안의 응답 시간 분포. 초 단위 칸을 돌려 쓰고, 칸마다 응답 시간 구간별 개수만 센다.
 * 기록은 초가 바뀔 때만 잠깐 잠그고, p95는 구간 경계값으로 근사한다 (실제 값보다 같거나 크게 나온다).
 */
public final class LatencyWindow {
    /** 구간 위 경계 (밀리초). 마지막 칸은 그보다 느린 응답 */
    static final long[] BOUNDS = {10, 25, 50, 100, 200, 300, 400, 600, 800, 1_000, 1_500, 2_000, 3_000, 5_000};
    private static final int BUCKETS = BOUNDS.length + 1;

    private final int seconds;
    private final AtomicLongArray slotSecond;
    private final AtomicLongArray counts;

    public LatencyWindow(int seconds) {
        if (seconds < 1) throw new IllegalArgumentException("seconds");
        this.seconds = seconds;
        // 지금 칸을 채우는 동안 지난 칸을 덜 지우도록 한 칸 더 둔다
        int slots = seconds + 1;
        this.slotSecond = new AtomicLongArray(slots);
        this.counts = new AtomicLongArray(slots * BUCKETS);
        for (int i = 0; i < slots; i++) slotSecond.set(i, Long.MIN_VALUE);
    }

    public record Summary(long requests, long p95Millis) {}

    public void record(long nowMillis, long elapsedMillis) {
        long second = Math.floorDiv(nowMillis, 1_000);
        int slot = (int) Math.floorMod(second, (long) slotSecond.length());
        if (slotSecond.get(slot) != second) {
            // 칸을 비운 뒤에 초를 바꿔야, 바뀐 초를 본 다른 요청의 기록이 지워지지 않는다. 칸마다 초당 한 번만 들어온다
            synchronized (this) {
                if (slotSecond.get(slot) != second) {
                    for (int b = 0; b < BUCKETS; b++) counts.set(slot * BUCKETS + b, 0);
                    slotSecond.set(slot, second);
                }
            }
        }
        counts.incrementAndGet(slot * BUCKETS + bucket(elapsedMillis));
    }

    /** 지금 초를 포함한 최근 seconds초 */
    public Summary summary(long nowMillis) {
        long nowSecond = Math.floorDiv(nowMillis, 1_000);
        long[] merged = new long[BUCKETS];
        long total = 0;
        for (int slot = 0; slot < slotSecond.length(); slot++) {
            long second = slotSecond.get(slot);
            if (second > nowSecond || second <= nowSecond - seconds) continue;
            for (int b = 0; b < BUCKETS; b++) {
                long c = counts.get(slot * BUCKETS + b);
                merged[b] += c;
                total += c;
            }
        }
        if (total == 0) return new Summary(0, 0);
        long rank = (long) Math.ceil(total * 0.95);
        long seen = 0;
        for (int b = 0; b < BUCKETS; b++) {
            seen += merged[b];
            if (seen >= rank) return new Summary(total, b < BOUNDS.length ? BOUNDS[b] : BOUNDS[BOUNDS.length - 1] * 2);
        }
        return new Summary(total, BOUNDS[BOUNDS.length - 1] * 2);
    }

    private static int bucket(long elapsedMillis) {
        for (int b = 0; b < BOUNDS.length; b++) {
            if (elapsedMillis <= BOUNDS[b]) return b;
        }
        return BOUNDS.length;
    }
}
