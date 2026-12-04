package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.lottery.mapper.LotteryMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * [L-03] 추첨 시각이 지난 추첨 실행, [L-04] 당첨 결제 기한 초과 정리, 결제가 다 끝난 추첨 마감.
 * Redis 분산 락으로 주기당 서버 1대만 실행한다.
 */
@Component
@Profile("cluster")
public class LotteryScheduler {
    private static final Logger log = LoggerFactory.getLogger(LotteryScheduler.class);
    private static final int BATCH_SIZE = 50;

    private final LotteryMapper mapper;
    private final LotteryDrawService drawService;
    private final LotteryWinService winService;
    private final SchedulerLock schedulerLock;

    public LotteryScheduler(LotteryMapper mapper, LotteryDrawService drawService, LotteryWinService winService,
                            SchedulerLock schedulerLock) {
        this.mapper = mapper;
        this.drawService = drawService;
        this.winService = winService;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 20_000)
    public void drawDueLotteries() {
        schedulerLock.tryRun("lottery-draw", Duration.ofSeconds(14), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            for (long lotteryId : mapper.findDueLotteryIds(now)) {
                try {
                    drawService.draw(lotteryId, now);
                } catch (RuntimeException e) {
                    log.error("[L-03] 추첨 실패 lotteryId={}", lotteryId, e);
                }
            }
        });
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 25_000)
    public void expireUnpaidWins() {
        schedulerLock.tryRun("lottery-expire-wins", Duration.ofSeconds(25), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            int expired = 0;
            for (long entryId : mapper.findForfeitDueEntryIds(now, BATCH_SIZE)) {
                try {
                    if (winService.expire(entryId, now)) expired++;
                } catch (RuntimeException e) {
                    log.warn("[L-04] 당첨 기한 초과 처리 실패 entryId={}", entryId, e);
                }
            }
            if (expired > 0) log.info("[L-04] 당첨 결제 기한 초과 {}건", expired);
            int completed = mapper.completeFinishedLotteries();
            if (completed > 0) log.info("[L-04] 당첨 결제가 끝난 추첨 {}건 마감", completed);
        });
    }
}
