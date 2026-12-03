package com.popcon.event.service;

import com.popcon.common.constant.Policy;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.TreeMap;

/**
 * [C-05] {@link EventViewCounter}에 모인 조회수를 {@link Policy#EVENT_VIEW_COUNT_FLUSH_MILLIS}마다 DB에 더한다.
 * 행사마다 UPDATE 한 번 (행사 ID 오름차순, 한 건씩 자기 트랜잭션). 서버를 내릴 때도 한 번 더 반영한다.
 */
@Component
public class EventViewCountFlusher {

    private static final Logger log = LoggerFactory.getLogger(EventViewCountFlusher.class);

    private final EventViewCounter counter;
    private final EventService eventService;

    public EventViewCountFlusher(EventViewCounter counter, EventService eventService) {
        this.counter = counter;
        this.eventService = eventService;
    }

    @Scheduled(fixedDelay = Policy.EVENT_VIEW_COUNT_FLUSH_MILLIS, initialDelay = Policy.EVENT_VIEW_COUNT_FLUSH_MILLIS)
    public void flush() {
        for (Map.Entry<Long, Long> entry : new TreeMap<>(counter.drain()).entrySet()) {
            try {
                eventService.addViewCount(entry.getKey(), entry.getValue());
            } catch (RuntimeException e) {
                // 잃지 않게 되돌려 두고 다음 주기에 다시 더한다
                counter.restore(entry.getKey(), entry.getValue());
                log.warn("[C-05] 행사 {} 조회수 +{} 반영 실패: {}", entry.getKey(), entry.getValue(), e.getMessage());
            }
        }
    }

    /** 서버 종료: 아직 더하지 않은 조회수를 반영한다 (DB 연결이 닫히기 전에 실행된다) */
    @PreDestroy
    public void flushOnShutdown() {
        flush();
    }
}
