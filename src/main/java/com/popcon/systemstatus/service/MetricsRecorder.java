package com.popcon.systemstatus.service;

import com.popcon.systemstatus.dto.SystemMetrics;
import com.popcon.systemstatus.dto.SystemMetrics.Point;
import com.popcon.systemstatus.dto.SystemMetrics.Series;
import com.popcon.ticketing.domain.ServerLoad;
import com.popcon.ticketing.service.ServerLoadMonitor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * [A] 그래프용 기록. 서버마다 몇 초 간격으로 받은 요청·응답 시간·오류·쿼리·CPU·메모리를 재서 Redis에 쌓는다.
 * 어느 서버가 답하든 모든 서버의 기록을 돌려준다. Redis가 없으면 답한 서버 한 대의 기록만 보인다.
 */
@Component
public class MetricsRecorder {
    /** 측정 간격 (초) */
    static final int STEP_SECONDS = 3;
    /** 기록을 남겨 두는 시간 (분). 화면에서 고를 수 있는 가장 긴 범위다 */
    public static final int KEEP_MINUTES = 30;

    private static final long KEEP_MS = KEEP_MINUTES * 60_000L;
    private static final String SERVERS = "popcon:system:metrics:servers";
    private static final String SERIES_PREFIX = "popcon:system:metrics:";

    private final StringRedisTemplate redis;
    private final TrafficCounter traffic;
    private final ServerLoadMonitor monitor;
    private final Deque<Point> local = new ArrayDeque<>();
    private long[] before;
    private long beforeAt;

    public MetricsRecorder(StringRedisTemplate redis, TrafficCounter traffic, ServerLoadMonitor monitor) {
        this.redis = redis;
        this.traffic = traffic;
        this.monitor = monitor;
    }

    @Scheduled(fixedRate = STEP_SECONDS * 1_000L)
    public void record() {
        long now = System.currentTimeMillis();
        long[] totals = {
                traffic.total(RequestCountFilter.KEY), traffic.total(RequestCountFilter.MILLIS_KEY),
                traffic.total(RequestCountFilter.ERROR_KEY), traffic.total(QueryCountInterceptor.KEY)};
        long[] last = before;
        long lastAt = beforeAt;
        before = totals;
        beforeAt = now;
        if (last == null || now <= lastAt) return;

        double seconds = (now - lastAt) / 1_000.0;
        long requests = totals[0] - last[0];
        ServerLoad load = monitor.sample(now);
        Runtime runtime = Runtime.getRuntime();
        Point point = new Point(now,
                round(requests / seconds),
                requests == 0 ? 0 : round((double) (totals[1] - last[1]) / requests),
                round((totals[2] - last[2]) / seconds),
                round((totals[3] - last[3]) / seconds),
                round(processCpu() * 100),
                (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024),
                load.dbActive());

        synchronized (local) {
            local.addLast(point);
            while (!local.isEmpty() && now - local.peekFirst().t() > KEEP_MS) local.removeFirst();
        }
        try {
            String key = SERIES_PREFIX + monitor.instanceId();
            redis.opsForZSet().add(key, encode(point), now);
            redis.opsForZSet().removeRangeByScore(key, Double.NEGATIVE_INFINITY, now - KEEP_MS);
            redis.expire(key, Duration.ofMillis(KEEP_MS));
            redis.opsForZSet().add(SERVERS, monitor.instanceId(), now);
        } catch (RuntimeException ignored) {
            // Redis가 없어도 이 서버 기록은 local로 보여 준다
        }
    }

    /** 최근 minutes분의 기록. 꺼진 서버도 기록이 남아 있는 동안은 함께 온다 */
    public SystemMetrics recent(int minutes) {
        long now = System.currentTimeMillis();
        long since = now - Math.max(1, Math.min(KEEP_MINUTES, minutes)) * 60_000L;
        List<Series> servers = new ArrayList<>();
        try {
            redis.opsForZSet().removeRangeByScore(SERVERS, Double.NEGATIVE_INFINITY, now - KEEP_MS);
            Set<String> ids = redis.opsForZSet().range(SERVERS, 0, -1);
            for (String id : ids == null ? Set.<String>of() : ids) {
                Set<String> rows = redis.opsForZSet().rangeByScore(SERIES_PREFIX + id, since, Double.POSITIVE_INFINITY);
                if (rows == null || rows.isEmpty()) continue;
                servers.add(new Series(id, rows.stream().map(MetricsRecorder::decode).toList()));
            }
        } catch (RuntimeException e) {
            servers.clear();
        }
        if (servers.isEmpty()) {
            synchronized (local) {
                servers.add(new Series(monitor.instanceId(), local.stream().filter(point -> point.t() >= since).toList()));
            }
        }
        return new SystemMetrics(now, STEP_SECONDS, servers);
    }

    /** 이 서버 프로세스가 쓰는 CPU. 코어 하나를 다 쓰면 1.0 (여러 코어를 쓰면 1을 넘는다). 잴 수 없으면 0 */
    private static double processCpu() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            double share = os.getProcessCpuLoad();
            return share < 0 ? 0 : share * os.getAvailableProcessors();
        }
        return 0;
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static String encode(Point p) {
        return p.t() + "," + p.requestsPerSecond() + "," + p.avgMillis() + "," + p.errorsPerSecond() + ","
                + p.queriesPerSecond() + "," + p.cpuPercent() + "," + p.heapMb() + "," + p.dbActive();
    }

    private static Point decode(String row) {
        String[] f = row.split(",");
        return new Point(Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                Double.parseDouble(f[4]), Double.parseDouble(f[5]), Long.parseLong(f[6]), Integer.parseInt(f[7]));
    }
}
