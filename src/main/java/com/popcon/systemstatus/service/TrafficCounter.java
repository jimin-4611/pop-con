package com.popcon.systemstatus.service;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * [A] 이 서버를 지나간 건수를 세어 "최근 1분에 몇 건"으로 돌려준다.
 * 서버마다 따로 센다 (여러 대를 띄우면 응답한 서버 한 대의 값이다).
 */
@Component
public class TrafficCounter {
    static final long WINDOW_MS = 60_000;

    private final Map<String, LongAdder> totals = new ConcurrentHashMap<>();
    private final Map<String, Deque<long[]>> samples = new ConcurrentHashMap<>();

    public void add(String key) {
        add(key, 1);
    }

    public void add(String key, long amount) {
        totals.computeIfAbsent(key, ignored -> new LongAdder()).add(amount);
    }

    /** 서버가 뜬 뒤부터 센 누적값 */
    public long total(String key) {
        LongAdder total = totals.get(key);
        return total == null ? 0 : total.sum();
    }

    /** 이 서버가 센 값의 최근 1분 증가량 */
    public long perMinute(String key, long now) {
        LongAdder total = totals.get(key);
        return perMinute(key, total == null ? 0 : total.sum(), now);
    }

    /** 밖에서 읽어 온 누적값(Redis 명령 수 등)의 최근 1분 증가량. 누적값이 줄었으면(재시작) 다시 센다 */
    public long perMinute(String key, long total, long now) {
        Deque<long[]> seen = samples.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (seen) {
            if (!seen.isEmpty() && seen.peekLast()[1] > total) seen.clear();
            seen.addLast(new long[]{now, total});
            // 1분보다 오래된 표본은 하나만 남긴다 (그 표본이 1분 전 값이다)
            while (seen.size() > 1) {
                Iterator<long[]> oldest = seen.iterator();
                oldest.next();
                if (now - oldest.next()[0] < WINDOW_MS) break;
                seen.removeFirst();
            }
            long[] first = seen.peekFirst();
            long elapsed = now - first[0];
            long grown = total - first[1];
            // 한동안 아무도 보지 않아 표본이 1분보다 오래됐으면 1분치로 줄인다
            return elapsed > WINDOW_MS ? Math.round((double) grown * WINDOW_MS / elapsed) : grown;
        }
    }
}
