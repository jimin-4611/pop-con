package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.waitlist.mapper.WaitlistMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * [W-07] 구매권 만료 제재: 최근 30일 안에 구매권을 15회 놓치면 7일 동안 대기 신청 제한 (member.waitlist_banned_until).
 * 23~08시에 발급된 구매권의 만료는 세지 않는다. 구매권 만료를 처리하는 트랜잭션 안에서 부른다.
 * TODO(확인 필요): 제재 중 이미 신청해 둔 대기는 그대로 둔다. 추첨 응모도 막을지는 설계서 확인
 */
@Component
@Profile("cluster")
public class OfferExpirySanction {
    private static final Logger log = LoggerFactory.getLogger(OfferExpirySanction.class);
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

    private final WaitlistMapper mapper;
    private final NotificationService notifications;

    public OfferExpirySanction(WaitlistMapper mapper, NotificationService notifications) {
        this.mapper = mapper;
        this.notifications = notifications;
    }

    /** 방금 만료 처리한(EXPIRED로 바꾼) 구매권까지 세어 기준을 넘으면 제한한다 */
    public void afterExpiry(long memberId, LocalDateTime now) {
        int recent = mapper.countSanctionExpiries(memberId, now.minusDays(Policy.OFFER_EXPIRY_SANCTION_WINDOW_DAYS),
                Policy.OFFER_SANCTION_EXCLUDE_FROM_HOUR, Policy.OFFER_SANCTION_EXCLUDE_TO_HOUR);
        if (!WaitlistRules.shouldBan(recent)) return;
        LocalDateTime until = now.plusDays(Policy.OFFER_EXPIRY_BAN_DAYS);
        mapper.banWaitlist(memberId, until);
        log.info("[W-07] 구매권 만료 제재 memberId={} recent={} until={}", memberId, recent, until);
        notifications.notifyAfterCommit(memberId, NotificationType.WAITLIST_OFFER, "취소표 대기 신청이 제한됐어요",
                "최근 " + Policy.OFFER_EXPIRY_SANCTION_WINDOW_DAYS + "일 동안 구매권을 " + recent + "번 놓쳐 "
                        + UNTIL.format(until) + "까지 대기 신청을 할 수 없어요.",
                WaitlistLinks.MY_WAITLIST);
    }
}
