package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.stay.mapper.StayReservationMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * [B-05] 결제 시간이 지난 숙소 예약을 만료시키고 재고를 돌려준다.
 * 서버 여러 대가 같이 돌아도 StayBookingService.expire가 예약 행을 잠그고 상태를 다시 보므로 한 번만 처리된다.
 */
@Component
public class StayExpiryScheduler {
    private static final Logger log = LoggerFactory.getLogger(StayExpiryScheduler.class);
    static final int BATCH_SIZE = 100;

    private final StayReservationMapper mapper;
    private final StayBookingService bookingService;

    public StayExpiryScheduler(StayReservationMapper mapper, StayBookingService bookingService) {
        this.mapper = mapper;
        this.bookingService = bookingService;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void expirePending() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);
        int expired = 0;
        for (long id : mapper.findExpiredIds(now, BATCH_SIZE)) {
            try {
                if (bookingService.expire(id, now)) expired++;
            } catch (RuntimeException e) {
                log.warn("[B-05] 숙소 예약 만료 처리 실패 stayReservationId={}", id, e);
            }
        }
        if (expired > 0) log.info("[B-05] 결제 시간 만료 숙소 예약 {}건", expired);
    }
}
