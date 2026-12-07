package com.popcon.search.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.event.domain.Category;
import com.popcon.search.domain.EventSearchDocument;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.dto.EventTagRow;
import com.popcon.search.dto.SearchIndexRetry;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.search.mapper.SearchIndexRetryMapper;
import com.popcon.search.repository.EventSearchEngine;
import com.popcon.search.repository.EventSearchEngine.SearchEngineException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * [S] MySQL event → Elasticsearch events 색인 동기화.
 * <ul>
 *   <li>전체 색인(fullSync): 시작할 때와 주기적으로. 보이는 행사(EventMapper visibleCondition)를 모두 넣고, 이번에 넣지 않은 문서는 지운다</li>
 *   <li>변경분 색인(deltaSync): event.updated_at이 바뀐 행사만. 보이지 않게 된 행사는 색인에서 지운다 (승인·반려·숨김 포함)</li>
 *   <li>한 건 색인(reindex): 등록·승인·수정 직후 ({@link EventIndexChangedEvent}). 실패하면 search_index_retry에 남긴다</li>
 * </ul>
 * 기준 데이터는 DB다 (공통 규칙 8). 색인이 틀려도 검색 결과 카드는 DB에서 다시 읽어 거른다.
 * TODO(확인 필요): 장소 이름·태그만 바뀌면 event.updated_at이 바뀌지 않아 다음 전체 색인 때 반영된다.
 */
@Service
public class EventIndexService {

    private static final Logger log = LoggerFactory.getLogger(EventIndexService.class);
    static final int BATCH_SIZE = 500;
    static final int RETRY_BATCH_SIZE = 50;
    /** 변경분 조회를 이만큼 겹쳐서 한다 (늦게 커밋된 트랜잭션·서버 시계 차이 대비). 다시 넣어도 결과는 같다 */
    static final int DELTA_OVERLAP_SECONDS = 60;
    /** 다른 서버가 남긴 전체 색인 완료 표시를 이 간격으로만 엔진에 다시 묻는다 (검색마다 묻지 않게) */
    static final long SHARED_READY_CHECK_MILLIS = 30_000;
    static final String ACTION_UPSERT = "UPSERT";
    static final String ACTION_DELETE = "DELETE";
    private static final int ERROR_MAX_LENGTH = 500;

    private final SearchEventMapper eventMapper;
    private final SearchIndexRetryMapper retryMapper;
    private final EventSearchEngine engine;
    private final boolean enabled;
    private final Clock clock;

    /** 이 서버가 전체 색인을 끝냈고 그 뒤 엔진 오류가 없었으면 true. false면 락을 잡았을 때 전체 색인부터 한다 */
    private final AtomicBoolean syncedHere = new AtomicBoolean(false);
    /** 마지막으로 확인한 공유 표시 (색인을 어느 서버가 했든) */
    private volatile boolean sharedReady;
    private volatile long nextSharedCheckAt;
    /** 다음 변경분 색인의 시작점 (event.updated_at 기준). 이 서버가 전체 색인을 하기 전에는 null */
    private volatile LocalDateTime watermark;

    @Autowired
    public EventIndexService(SearchEventMapper eventMapper, SearchIndexRetryMapper retryMapper,
                             EventSearchEngine engine,
                             @Value("${popcon.search.engine-enabled:true}") boolean enabled) {
        this(eventMapper, retryMapper, engine, enabled, Clock.system(Policy.ZONE));
    }

    EventIndexService(SearchEventMapper eventMapper, SearchIndexRetryMapper retryMapper, EventSearchEngine engine,
                      boolean enabled, Clock clock) {
        this.eventMapper = eventMapper;
        this.retryMapper = retryMapper;
        this.engine = engine;
        this.enabled = enabled;
        this.clock = clock;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 검색을 엔진으로 해도 되면 true. 색인 락을 잡지 못하는 서버도 다른 서버가 끝낸 전체 색인을 쓰도록
     * 색인에 남은 완료 표시를 본다. 그 전이거나 엔진이 응답하지 않으면 검색을 MySQL로 한다
     */
    public boolean isReady() {
        if (!enabled) return false;
        if (syncedHere.get()) return true;
        long now = clock.millis();
        if (now >= nextSharedCheckAt) {
            // 엔진이 느릴 때 동시에 들어온 검색이 모두 엔진을 부르지 않게 먼저 다음 확인 시각을 옮긴다
            nextSharedCheckAt = now + SHARED_READY_CHECK_MILLIS;
            try {
                sharedReady = engine.isFullSynced();
            } catch (SearchEngineException e) {
                sharedReady = false;
                log.debug("[S] 전체 색인 완료 표시를 확인하지 못했습니다: {}", e.getMessage());
            }
        }
        return sharedReady;
    }

    /** 이 서버가 변경분 색인을 이어 갈 시작점이 없으면 true. 스케줄러는 이때 전체 색인부터 한다 */
    public boolean needsFullSync() {
        return !syncedHere.get();
    }

    /**
     * 엔진이 응답하지 않으면 스케줄러가 알려 준다. 이 서버는 다음에 락을 잡으면 전체 색인부터 하고,
     * 그 전에는 공유 표시를 다시 확인해 엔진이 응답하면 바로 검색에 쓴다
     */
    public void markNotReady() {
        syncedHere.set(false);
        sharedReady = false;
        nextSharedCheckAt = 0;
    }

    /** 락 없이 전체 색인 (테스트·단일 서버용). @return 색인한 행사 수 */
    public int fullSync() {
        return fullSync(() -> true);
    }

    /**
     * 전체 색인. 서버 여러 대의 전체 색인이 겹치면 늦게 시작한 쪽의 정리(deleteNotSyncedSince)가
     * 먼저 시작한 쪽이 옛 stamp로 덮어쓴 문서를 지운다. 그래서 묶음을 쓰기 전과 정리 전마다 keepLock으로 락을 늘리고,
     * 락을 잃었으면(false) 더 쓰지도 지우지도 않고 멈춘다. 이 서버는 다음 차례에 전체 색인을 처음부터 다시 한다.
     *
     * @param keepLock 락을 늘리고 아직 이 서버 것인지 돌려준다 (SchedulerLock.Lease#renew)
     * @return 색인한 행사 수
     * @throws FullSyncAbortedException 도중에 락을 잃었을 때
     */
    public synchronized int fullSync(BooleanSupplier keepLock) {
        if (!enabled) return 0;
        LocalDateTime startedAt = LocalDateTime.now(clock);
        long stamp = clock.millis();
        engine.ensureIndex();
        int count = 0;
        long afterId = 0;
        while (true) {
            List<EventIndexRow> rows = eventMapper.findVisibleIndexRows(afterId, BATCH_SIZE);
            if (rows.isEmpty()) break;
            List<EventSearchDocument> documents = toDocuments(rows, stamp);
            requireLock(keepLock);
            engine.upsert(documents);
            count += rows.size();
            afterId = rows.get(rows.size() - 1).eventId();
            if (rows.size() < BATCH_SIZE) break;
        }
        requireLock(keepLock);
        engine.deleteNotSyncedSince(stamp);
        engine.markFullSynced(stamp);
        watermark = startedAt.minusSeconds(DELTA_OVERLAP_SECONDS);
        syncedHere.set(true);
        return count;
    }

    /** @return 반영한 행사 수. 이 서버가 전체 색인을 하기 전이면 0 (스케줄러가 전체 색인부터 한다) */
    public synchronized int deltaSync() {
        LocalDateTime since = watermark;
        if (!enabled || since == null) return 0;
        LocalDateTime startedAt = LocalDateTime.now(clock);
        long stamp = clock.millis();
        int count = 0;
        // 같은 수정 시각에 행사가 많아도 끝나도록 (updated_at, event_id) 순서로 끊어 읽는다
        long afterId = 0;
        while (true) {
            List<EventIndexRow> rows = eventMapper.findChangedIndexRows(since, afterId, BATCH_SIZE);
            if (rows.isEmpty()) break;
            apply(rows, stamp);
            count += rows.size();
            EventIndexRow last = rows.get(rows.size() - 1);
            since = last.updatedAt();
            afterId = last.eventId();
            if (rows.size() < BATCH_SIZE) break;
        }
        // 실패하면(예외) 시작점을 그대로 두어 다음에 다시 한다
        watermark = startedAt.minusSeconds(DELTA_OVERLAP_SECONDS);
        return count;
    }

    /**
     * 한 건 색인. 엔진이 실패하면 search_index_retry에 남기고 false.
     * 다른 트랜잭션의 커밋 뒤(@TransactionalEventListener)에서도 부를 수 있게 새 트랜잭션에서 돈다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean reindex(long eventId) {
        if (!enabled) return false;
        EventIndexRow row = eventMapper.findIndexRow(eventId);
        String action = row != null && row.isVisible() ? ACTION_UPSERT : ACTION_DELETE;
        try {
            applyOne(eventId, row, clock.millis());
            return true;
        } catch (SearchEngineException e) {
            log.warn("[S] 행사 {} 색인 실패, 재시도 대기열에 남깁니다: {}", eventId, e.getMessage());
            if (retryMapper.updatePending(eventId, action, trim(e.getMessage())) == 0) {
                retryMapper.insert(eventId, action, trim(e.getMessage()),
                        LocalDateTime.now(clock).plusSeconds(Policy.SEARCH_INDEX_RETRY_BASE_SECONDS));
            }
            return false;
        }
    }

    /** 재시도 대기열 처리. 엔진이 다시 실패하면 나머지는 다음 차례로 미룬다. @return 성공한 수 */
    public int processRetries() {
        if (!enabled) return 0;
        LocalDateTime now = LocalDateTime.now(clock);
        int done = 0;
        for (SearchIndexRetry retry : retryMapper.findDue(now, RETRY_BATCH_SIZE)) {
            try {
                applyOne(retry.eventId(), eventMapper.findIndexRow(retry.eventId()), clock.millis());
                retryMapper.markDone(retry.retryId());
                done++;
            } catch (SearchEngineException e) {
                int attempts = (retry.attemptCount() == null ? 0 : retry.attemptCount()) + 1;
                boolean giveUp = attempts >= Policy.SEARCH_INDEX_MAX_RETRY;
                long wait = (long) Policy.SEARCH_INDEX_RETRY_BASE_SECONDS << Math.min(attempts, 10);
                retryMapper.markFailed(retry.retryId(), giveUp ? "FAILED" : "PENDING", trim(e.getMessage()),
                        now.plusSeconds(wait));
                if (giveUp) {
                    log.error("[S] 행사 {} 색인을 {}번 실패해 포기합니다 (다음 전체 색인 때 다시 들어갑니다)",
                            retry.eventId(), attempts);
                }
                break;
            }
        }
        return done;
    }

    private static void requireLock(BooleanSupplier keepLock) {
        if (!keepLock.getAsBoolean()) {
            throw new FullSyncAbortedException();
        }
    }

    /** 전체 색인 도중 색인 락을 잃었다. 겹친 다른 서버의 문서를 지우지 않으려고 멈춘다 */
    public static class FullSyncAbortedException extends RuntimeException {
        FullSyncAbortedException() {
            super("색인 락을 잃어 전체 색인을 멈췄습니다");
        }
    }

    private void apply(List<EventIndexRow> rows, long stamp) {
        List<EventIndexRow> visible = new ArrayList<>();
        for (EventIndexRow row : rows) {
            if (row.isVisible()) {
                visible.add(row);
            } else {
                engine.delete(row.eventId());
            }
        }
        if (!visible.isEmpty()) {
            engine.upsert(toDocuments(visible, stamp));
        }
    }

    private void applyOne(long eventId, EventIndexRow row, long stamp) {
        if (row == null || !row.isVisible()) {
            engine.delete(eventId);
        } else {
            engine.upsert(toDocuments(List.of(row), stamp));
        }
    }

    List<EventSearchDocument> toDocuments(List<EventIndexRow> rows, long stamp) {
        Map<Long, List<String>> tags = new HashMap<>();
        List<Long> ids = rows.stream().map(EventIndexRow::eventId).toList();
        for (EventTagRow tag : eventMapper.findTags(ids)) {
            tags.computeIfAbsent(tag.eventId(), k -> new ArrayList<>()).add(tag.tag());
        }
        List<EventSearchDocument> docs = new ArrayList<>(rows.size());
        for (EventIndexRow row : rows) {
            Category category = Category.fromParam(row.category());
            docs.add(new EventSearchDocument(row.eventId(), row.title(), row.venueName(), row.venueAddress(),
                    row.organizerName(), tags.getOrDefault(row.eventId(), List.of()), row.category(),
                    category == null ? null : category.getLabel(), row.genreName(), row.saleType(),
                    row.startDate(), row.endDate(), stamp));
        }
        return docs;
    }

    private static String trim(String message) {
        if (message == null) return null;
        return message.length() <= ERROR_MAX_LENGTH ? message : message.substring(0, ERROR_MAX_LENGTH);
    }
}
