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
 * 락을 못 잡은 서버도 색인에 남은 전체 색인 완료 표시로 엔진 검색을 쓴다 ({@link EventIndexService#isReady()}).
 * <p>Redis가 응답하지 않으면 어느 서버도 이 작업을 하지 않는다. 락 없이 여러 서버가 전체 색인을 겹쳐 하면
 * 서로 넣은 문서를 deleteNotSyncedSince로 지울 수 있어서다. 그동안 이미 만든 색인으로 검색하고,
 * 등록·수정 직후 한 건 색인(EventIndexListener)은 계속 된다. 변경분 색인·재시도는 Redis가 돌아오면 이어서 한다.
 * 색인이 한 번도 만들어지지 않은 채 Redis가 죽어 있으면 검색은 계속 MySQL로 한다.
 * <p>전체 색인은 락 TTL({@link #LOCK_TTL})보다 오래 걸릴 수 있어 묶음마다 락을 늘린다 ({@link EventIndexService#fullSync(java.util.function.BooleanSupplier)}).
 * 한 묶음은 MySQL 조회 + ES bulk 한 번(소켓 타임아웃 5초)이라 TTL 안에 끝난다. 늘리지 못하면(락을 잃었으면) 멈춘다.
 */
@Component
public class EventIndexScheduler {

    private static final Logger log = LoggerFactory.getLogger(EventIndexScheduler.class);
    static final Duration LOCK_TTL = Duration.ofSeconds(25);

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
            schedulerLock.tryRunRenewing("event-index-sync", LOCK_TTL, lease -> {
                long now = System.currentTimeMillis();
                // 다른 서버가 색인을 끝냈어도 이 서버에는 변경분 시작점이 없으므로 전체 색인부터 한다
                if (indexService.needsFullSync() || now - lastFullSyncAt >= fullSyncIntervalMillis) {
                    int count = indexService.fullSync(lease::renew);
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
