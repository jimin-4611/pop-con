package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.DrawSeat;
import com.popcon.lottery.mapper.LotteryMapper.EntryGrade;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.service.LotteryRules.DrawEntry;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.notification.service.NotificationService.Notice;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.service.WaitlistLinks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

/**
 * [L-03] 추첨 실행. 추첨 시각이 지난 추첨을 한 트랜잭션에서 처리한다.
 * 잠금 순서: 추첨 행(FOR UPDATE SKIP LOCKED, 다른 서버가 하고 있으면 건너뜀) → 빈 좌석(seat_id 오름차순, 회차 단위 한 번).
 * 당첨 좌석은 당첨자 HOLD(만료 = 결제 기한 24시간)로 잡고 lottery_win_seat에 남긴다. 결제는 구매권과 같은 예매 흐름을 쓴다.
 * 당첨·낙첨 알림은 커밋 후에 나간다 (공통 규칙 9).
 */
@Service
@Profile("cluster")
public class LotteryDrawService {
    private static final Logger log = LoggerFactory.getLogger(LotteryDrawService.class);
    private static final DateTimeFormatter DEADLINE = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

    private final LotteryMapper mapper;
    private final WaitlistMapper saleMapper;
    private final NotificationService notifications;
    private final Random random;

    @Autowired
    public LotteryDrawService(LotteryMapper mapper, WaitlistMapper saleMapper, NotificationService notifications) {
        this(mapper, saleMapper, notifications, new SecureRandom());
    }

    /** 테스트용: 섞는 순서를 고정한다 */
    LotteryDrawService(LotteryMapper mapper, WaitlistMapper saleMapper, NotificationService notifications,
                       Random random) {
        this.mapper = mapper;
        this.saleMapper = saleMapper;
        this.notifications = notifications;
        this.random = random;
    }

    /** @return 이번에 추첨했으면 true */
    @Transactional
    public boolean draw(long lotteryId, LocalDateTime now) {
        LotteryRow lottery = mapper.lockLotterySkipLocked(lotteryId);
        if (lottery == null || now.isBefore(lottery.drawAt())) return false;
        if (!List.of("READY", "OPEN", "CLOSED").contains(lottery.status())) return false;
        SaleTicketing ticketing = saleMapper.findTicketingByEvent(lottery.eventId());
        if (ticketing == null) {
            log.error("[L-03] 추첨 회차의 티켓팅이 없음 lotteryId={}", lotteryId);
            return false;
        }
        // 정지·숨김 등 판매 중이 아닌 행사는 좌석을 잡거나 알리지 않는다 (W-03 배정과 같은 기준). 다시 승인되면 다음 차례에 추첨한다
        if (!"APPROVED".equals(ticketing.eventStatus())) {
            log.info("[L-03] 승인 상태가 아닌 행사라 추첨 보류 lotteryId={} eventStatus={}", lotteryId, ticketing.eventStatus());
            return false;
        }

        List<EntryRow> entries = mapper.findAppliedEntries(lotteryId);
        Map<Long, List<Integer>> grades = entries.isEmpty() ? Map.of()
                : mapper.findEntryGrades(entries.stream().map(EntryRow::entryId).toList()).stream()
                .collect(Collectors.groupingBy(EntryGrade::entryId,
                        Collectors.mapping(EntryGrade::price, Collectors.toList())));
        List<DrawSeat> seats = mapper.lockAvailableSeats(ticketing.layoutId());
        List<DrawEntry> drawEntries = entries.stream().map(entry -> new DrawEntry(entry.entryId(), entry.memberId(),
                entry.qty(), grades.getOrDefault(entry.entryId(), List.of()))).toList();
        Map<Long, List<Long>> winners = LotteryRules.draw(drawEntries, seats, random);

        LocalDateTime payDeadline = now.plusHours(Policy.LOTTERY_PAY_HOURS);
        String eventName = EventLabel.withRound(ticketing.title(), ticketing.roundNo());
        String link = WaitlistLinks.MY_WAITLIST;
        // 응모자 수만큼 알림이 나가므로 한 묶음으로 저장한다 (커밋 뒤 한 트랜잭션, 여러 행 INSERT)
        List<Notice> notices = new ArrayList<>(entries.size());
        for (EntryRow entry : entries) {
            List<Long> seatIds = winners.get(entry.entryId());
            if (seatIds == null) continue;
            mapper.insertWinSeats(lotteryId, entry.entryId(), seatIds);
            if (mapper.holdSeatsForWinner(seatIds, entry.memberId(), payDeadline) != seatIds.size()) {
                throw new IllegalStateException("[L-03] 당첨 좌석을 잡지 못함 lotteryId=" + lotteryId + " seats=" + seatIds);
            }
            mapper.markWon(entry.entryId(), payDeadline, now);
            notices.add(new Notice(entry.memberId(), NotificationType.LOTTERY_RESULT, "추첨에 당첨됐어요",
                    eventName + " " + seatIds.size() + "매. " + DEADLINE.format(payDeadline)
                            + "까지 결제해 주세요.", link));
        }
        mapper.markLost(lotteryId, now);
        for (EntryRow entry : entries) {
            if (winners.containsKey(entry.entryId())) continue;
            notices.add(new Notice(entry.memberId(), NotificationType.LOTTERY_RESULT,
                    "아쉽게도 당첨되지 않았어요", eventName + " 추첨 결과를 확인해 주세요.", link));
        }
        notifications.notifyAllAfterCommit(notices);
        mapper.markDrawn(lotteryId, now);
        log.info("[L-03] 추첨 완료 lotteryId={} entries={} winners={} seats={}", lotteryId, entries.size(),
                winners.size(), seats.size());
        return true;
    }
}
