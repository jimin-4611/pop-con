package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.LatencyWindow;
import com.popcon.ticketing.domain.ServerLoad;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * [T-18] 이 서버의 부하를 잰다: 예매 API 응답 시간 p95, 처리 중인 요청 수, DB 커넥션 대기, CPU.
 * 요청 기록은 {@link com.popcon.ticketing.config.BookingLoadFilter}가 한다.
 */
@Component
public class ServerLoadMonitor {
    private final LatencyWindow latency = new LatencyWindow(Policy.SERVER_LOAD_WINDOW_SECONDS);
    private final AtomicInteger inFlight = new AtomicInteger();
    private final ObjectProvider<DataSource> dataSource;
    private final String instanceId = instanceName();
    private volatile HikariPoolMXBean pool;

    public ServerLoadMonitor(ObjectProvider<DataSource> dataSource) {
        this.dataSource = dataSource;
    }

    public String instanceId() {
        return instanceId;
    }

    public void begin() {
        inFlight.incrementAndGet();
    }

    public void end(long startedAt, long now) {
        inFlight.decrementAndGet();
        latency.record(now, now - startedAt);
    }

    public ServerLoad sample(long now) {
        LatencyWindow.Summary summary = latency.summary(now);
        HikariPoolMXBean hikari = pool();
        int dbActive = hikari == null ? 0 : hikari.getActiveConnections();
        int dbMax = hikari == null ? 0 : hikari.getTotalConnections();
        int dbWaiting = hikari == null ? 0 : hikari.getThreadsAwaitingConnection();
        return new ServerLoad(instanceId, summary.requests(), summary.p95Millis(), Math.max(0, inFlight.get()),
                dbActive, dbMax, dbWaiting, cpu(), now);
    }

    private HikariPoolMXBean pool() {
        if (pool != null) return pool;
        try {
            DataSource ds = dataSource.getIfAvailable();
            if (ds != null && ds.isWrapperFor(HikariDataSource.class)) {
                pool = ds.unwrap(HikariDataSource.class).getHikariPoolMXBean();
            }
        } catch (Exception ignored) {
            // 커넥션 풀을 읽지 못해도 응답 시간·CPU로 판단한다
        }
        return pool;
    }

    /** 컨테이너에 CPU 제한이 있으면 그 한도 기준이다. 측정할 수 없으면 -1 */
    private static double cpu() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            return os.getCpuLoad();
        }
        return -1;
    }

    private static String instanceName() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "app";
        }
        return host + "-" + UUID.randomUUID().toString().substring(0, 6);
    }
}
