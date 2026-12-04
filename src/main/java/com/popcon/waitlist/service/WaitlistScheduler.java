package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * [W-03][W-07] 구매권 만료 정리, [공통 규칙 7] 판매 종료 회차의 대기 마감.
 * Redis 분산 락으로 주기당 서버 1대만 실행한다.
 */
@Component
@Profile("cluster")
public class WaitlistScheduler {
    private static final Logger log = LoggerFactory.getLogger(WaitlistScheduler.class);
    private static final int BATCH_SIZE = 50;

    private final WaitlistMapper mapper;
    private final WaitlistOfferService offerService;
    private final SchedulerLock schedulerLock;

    public WaitlistScheduler(WaitlistMapper mapper, WaitlistOfferService offerService,
                             SchedulerLock schedulerLock) {
        this.mapper = mapper;
        this.offerService = offerService;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 15_000)
    public void expireOffers() {
        schedulerLock.tryRun("waitlist-expire-offers", Duration.ofSeconds(9), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            int expired = 0;
            for (long waitlistId : mapper.findExpiredOfferWaitlists(now, BATCH_SIZE)) {
                try {
                    if (offerService.expire(waitlistId, now)) expired++;
                } catch (RuntimeException e) {
                    log.warn("[W-07] 구매권 만료 처리 실패 waitlistId={}", waitlistId, e);
                }
            }
            if (expired > 0) log.info("[W-07] 구매권 만료 {}건", expired);
        });
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void closeEndedSales() {
        schedulerLock.tryRun("waitlist-close-ended-sales", Duration.ofSeconds(55), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            List<WaitlistRow> rows = mapper.findWaitingToClose(now, BATCH_SIZE * 4);
            if (rows.isEmpty()) return;
            try {
                int closed = offerService.closeForSaleEnd(rows, now);
                if (closed > 0) log.info("[W-01] 판매 종료로 대기 마감 {}건", closed);
            } catch (RuntimeException e) {
                log.warn("[W-01] 판매 종료 대기 마감 실패", e);
            }
        });
    }
}
