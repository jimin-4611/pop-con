package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/** [T-06] 만료된 선점 반환. Redis 분산 락으로 주기당 서버 1대만 실행한다 */
@Component
@Profile("cluster")
public class HoldExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(HoldExpiryScheduler.class);
    private static final int BATCH_SIZE = 100;

    private final TicketingBookingMapper mapper;
    private final ReservationStateService stateService;
    private final SchedulerLock schedulerLock;

    public HoldExpiryScheduler(TicketingBookingMapper mapper, ReservationStateService stateService,
                               SchedulerLock schedulerLock) {
        this.mapper = mapper;
        this.stateService = stateService;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 10_000)
    public void releaseExpiredHolds() {
        schedulerLock.tryRun("hold-expiry", Duration.ofSeconds(4), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            int released = 0;
            for (long reservationId : mapper.findExpiredReservationIds(now, BATCH_SIZE)) {
                try {
                    if (stateService.expire(reservationId, now)) released++;
                } catch (RuntimeException e) {
                    log.warn("[T-06] 선점 만료 처리 실패 reservationId={}", reservationId, e);
                }
            }
            if (released > 0) log.info("[T-06] 만료 선점 반환 {}건", released);
        });
    }
}
