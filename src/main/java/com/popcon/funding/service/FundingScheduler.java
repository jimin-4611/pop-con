package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingPledgeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * [F] 후원 선점 만료와 마감 정산을 주기적으로 돌린다. 한 건씩 따로 트랜잭션이라 한 건이 실패해도 나머지는 진행된다.
 * Redis 분산 락으로 주기당 서버 1대만 실행한다.
 * 펀딩 테이블이 없는 DB(공유 개발 DB 등)에서는 popcon.funding.scheduler-enabled=false로 끈다.
 */
@Component
@ConditionalOnProperty(name = "popcon.funding.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class FundingScheduler {
    private static final Logger log = LoggerFactory.getLogger(FundingScheduler.class);
    static final int BATCH_SIZE = 100;

    private final FundingMapper fundingMapper;
    private final FundingPledgeMapper pledgeMapper;
    private final FundingPledgeService pledgeService;
    private final FundingSettlementService settlementService;
    private final SchedulerLock schedulerLock;

    public FundingScheduler(FundingMapper fundingMapper, FundingPledgeMapper pledgeMapper,
                            FundingPledgeService pledgeService, FundingSettlementService settlementService,
                            SchedulerLock schedulerLock) {
        this.fundingMapper = fundingMapper;
        this.pledgeMapper = pledgeMapper;
        this.pledgeService = pledgeService;
        this.settlementService = settlementService;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void expirePledges() {
        schedulerLock.tryRun("funding-expire-pledges", Duration.ofSeconds(25), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            int expired = 0;
            try {
                for (long pledgeId : pledgeMapper.findExpiredPendingIds(now, BATCH_SIZE)) {
                    try {
                        if (pledgeService.expire(pledgeId, now)) expired++;
                    } catch (RuntimeException e) {
                        log.warn("[F] 후원 선점 만료 처리 실패 pledgeId={}", pledgeId, e);
                    }
                }
            } catch (DataAccessException e) {
                log.warn("[F] 만료 후원 조회 실패 (펀딩 테이블 확인): {}", e.getMostSpecificCause().getMessage());
            }
            if (expired > 0) log.info("[F] 만료 후원 선점 반환 {}건", expired);
        });
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    public void settleFundings() {
        schedulerLock.tryRun("funding-settle", Duration.ofSeconds(55), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            try {
                for (long fundingId : fundingMapper.findDueFundingIds(now, BATCH_SIZE)) {
                    try {
                        String result = settlementService.settle(fundingId, now);
                        if (result != null) log.info("[F] 펀딩 정산 fundingId={} result={}", fundingId, result);
                    } catch (RuntimeException e) {
                        log.warn("[F] 펀딩 정산 실패 fundingId={}", fundingId, e);
                    }
                }
            } catch (DataAccessException e) {
                log.warn("[F] 정산 대상 조회 실패 (펀딩 테이블 확인): {}", e.getMostSpecificCause().getMessage());
            }
        });
    }
}
