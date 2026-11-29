package com.popcon.search.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * [S] 커밋 뒤 한 건 색인. 요청 스레드를 붙잡지 않게 기본 실행기(applicationTaskExecutor)에서 돈다.
 * 트랜잭션 밖에서 발행해도(fallbackExecution) 바로 색인한다. 실패는 reindex가 search_index_retry에 남긴다.
 */
@Component
public class EventIndexListener {

    private static final Logger log = LoggerFactory.getLogger(EventIndexListener.class);

    private final EventIndexService indexService;

    public EventIndexListener(EventIndexService indexService) {
        this.indexService = indexService;
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChanged(EventIndexChangedEvent event) {
        try {
            indexService.reindex(event.eventId());
        } catch (RuntimeException e) {
            // DB 오류 등. 변경분 색인이 다시 집어 간다
            log.warn("[S] 행사 {} 색인 요청 처리 실패: {}", event.eventId(), e.getMessage());
        }
    }
}
