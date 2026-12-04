package com.popcon.entry.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.entry.dto.EntryRows.ExpiredHold;
import com.popcon.entry.mapper.EntryTicketMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/** [P] 결제하지 않고 만료된 입장권 선점을 반환한다 (held_qty 되돌림). Redis 분산 락으로 주기당 서버 1대만 실행한다 */
@Component
public class EntryHoldExpiryScheduler {

    private static final Logger log = LoggerFactory.getLogger(EntryHoldExpiryScheduler.class);
    private static final int BATCH = 100;

    private final EntryTicketMapper mapper;
    private final EntryTicketService service;
    private final SchedulerLock schedulerLock;

    public EntryHoldExpiryScheduler(EntryTicketMapper mapper, EntryTicketService service,
                                    SchedulerLock schedulerLock) {
        this.mapper = mapper;
        this.service = service;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 15_000)
    public void expire() {
        schedulerLock.tryRun("entry-hold-expiry", Duration.ofSeconds(9), () -> {
            try {
                for (ExpiredHold hold : mapper.findExpiredHolds(LocalDateTime.now(Policy.ZONE), BATCH)) {
                    try {
                        service.expire(hold.holdId(), hold.ticketTypeId(), hold.qty());
                    } catch (RuntimeException e) {
                        log.warn("[P] 입장권 선점 {} 만료 처리 실패: {}", hold.holdId(), e.getMessage());
                    }
                }
            } catch (RuntimeException e) {
                log.warn("[P] 입장권 선점 만료 조회 실패: {}", e.getMessage());
            }
        });
    }
}
