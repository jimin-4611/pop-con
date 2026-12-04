package com.popcon.search.service;

import com.popcon.common.lock.SchedulerLock;
import com.popcon.search.repository.EventSearchEngine.SearchEngineException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * [S] 색인 주기 작업: 처음(또는 엔진이 다시 살아나면) 전체 색인, 그 뒤로는 변경분 색인 + 재시도 대기열.
 * 일정 시간마다 전체 색인을 다시 해서 장소·태그 변경, 지워진 행사를 정리한다.
 * Redis 분산 락으로 다중 서버 중 1대만 실행해 중복 색인(docs.deleted 누적)을 막는다.
 */
@Component
public class EventIndexScheduler {

    private static final Logger log = LoggerFactory.getLogger(EventIndexScheduler.class);

    private final EventIndexService indexService;
    private final SchedulerLock schedulerLock;
    private final long fullSyncIntervalMillis;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile long lastFullSyncAt;
    private volatile boolean engineWasDown;

    public EventIndexScheduler(EventIndexService indexService,
                               SchedulerLock schedulerLock,
                               @Value("${popcon.search.full-sync-interval-ms:21600000}") long fullSyncIntervalMillis) {
        this.indexService = indexService;
        this.schedulerLock = schedulerLock;
        this.fullSyncIntervalMillis = fullSyncIntervalMillis;
    }

    @Async
    @Scheduled(initialDelayString = "${popcon.search.sync-initial-delay-ms:5000}",
               fixedDelayString = "${popcon.search.sync-interval-ms:30000}")
    public void sync() {
        if (!indexService.isEnabled() || !running.compareAndSet(false, true)) {
            return;
        }
        try {
            schedulerLock.tryRun("event-index-sync", Duration.ofSeconds(25), () -> {
                long now = System.currentTimeMillis();
                if (!indexService.isReady() || now - lastFullSyncAt >= fullSyncIntervalMillis) {
                    int count = indexService.fullSync();
                    lastFullSyncAt = now;
                    log.info("[S] 행사 전체 색인 완료: {}건", count);
                } else {
                    indexService.deltaSync();
                }
                indexService.processRetries();
                if (engineWasDown) {
                    log.info("[S] 검색 엔진에 다시 연결됐습니다");
                    engineWasDown = false;
                }
            });
        } catch (SearchEngineException e) {
            indexService.markNotReady();
            if (!engineWasDown) {
                log.warn("[S] 검색 엔진에 연결하지 못했습니다. 검색은 MySQL로 합니다: {}", e.getMessage());
                engineWasDown = true;
            }
        } catch (RuntimeException e) {
            log.warn("[S] 색인 작업 실패: {}", e.getMessage());
        } finally {
            running.set(false);
        }
    }
}
