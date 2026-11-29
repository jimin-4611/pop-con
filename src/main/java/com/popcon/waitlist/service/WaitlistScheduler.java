package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [W-03][W-07] 구매권 만료 정리, [공통 규칙 7] 판매 종료 회차의 대기 마감.
 * Spring 여러 대가 함께 돌려도 좌석 잠금과 조건부 UPDATE로 한 번만 처리된다.
 */
@Component
@Profile("cluster")
public class WaitlistScheduler {
    private static final Logger log = LoggerFactory.getLogger(WaitlistScheduler.class);
    private static final int BATCH_SIZE = 50;

    private final WaitlistMapper mapper;
    private final WaitlistOfferService offerService;

    public WaitlistScheduler(WaitlistMapper mapper, WaitlistOfferService offerService) {
        this.mapper = mapper;
        this.offerService = offerService;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 15_000)
    public void expireOffers() {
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
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void closeEndedSales() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        List<WaitlistRow> rows = mapper.findWaitingToClose(now, BATCH_SIZE * 4);
        if (rows.isEmpty()) return;
        try {
            int closed = offerService.closeForSaleEnd(rows, now);
            if (closed > 0) log.info("[W-01] 판매 종료로 대기 마감 {}건", closed);
        } catch (RuntimeException e) {
            log.warn("[W-01] 판매 종료 대기 마감 실패", e);
        }
    }
}
