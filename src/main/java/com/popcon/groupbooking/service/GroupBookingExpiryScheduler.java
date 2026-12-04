package com.popcon.groupbooking.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.lock.SchedulerLock;
import com.popcon.groupbooking.mapper.GroupBookingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/** [T-20] 제한 시각이 지난 그룹 예매 정리. Redis 분산 락으로 주기당 서버 1대만 실행한다 */
@Component
@Profile("cluster")
public class GroupBookingExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(GroupBookingExpiryScheduler.class);
    private static final int BATCH_SIZE = 100;

    private final GroupBookingMapper groups;
    private final GroupBookingWriter writer;
    private final SchedulerLock schedulerLock;

    public GroupBookingExpiryScheduler(GroupBookingMapper groups, GroupBookingWriter writer,
                                       SchedulerLock schedulerLock) {
        this.groups = groups;
        this.writer = writer;
        this.schedulerLock = schedulerLock;
    }

    @Scheduled(fixedDelay = 5_000, initialDelay = 10_000)
    public void closeExpiredGroups() {
        schedulerLock.tryRun("group-booking-expiry", Duration.ofSeconds(4), () -> {
            LocalDateTime now = LocalDateTime.now(Policy.ZONE);
            int closed = 0;
            for (long groupId : groups.findExpiredGroupIds(now, BATCH_SIZE)) {
                try {
                    if (writer.expire(groupId, now)) closed++;
                } catch (RuntimeException e) {
                    log.warn("[T-20] 그룹 예매 만료 처리 실패 groupId={}", groupId, e);
                }
            }
            if (closed > 0) log.info("[T-20] 만료 그룹 예매 정리 {}건", closed);
        });
    }
}
