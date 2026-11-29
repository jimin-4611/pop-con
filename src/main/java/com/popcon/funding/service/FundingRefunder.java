package com.popcon.funding.service;

import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPledgeMapper.Backer;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * [F] 펀딩 실패·취소, 버스 운행 취소 때 결제 확정 후원을 REFUNDED로 바꾸고 후원자에게 알린다.
 * 호출하는 서비스 트랜잭션 안에서만 쓴다 (펀딩 행을 먼저 잠근 뒤). 알림은 커밋 후에 저장된다 (공통 규칙 9).
 * <p>TODO(확인 필요): 결제 서버에 FUNDING 주문 유형이 없어 실제 PG 환불(payment_refund)을 만들지 않고 상태만 바꾼다.
 * 결제 연동 뒤에는 여기서 payment_refund 행을 넣고 결제 서버 환불 처리기에 맡긴다.
 */
@Service
public class FundingRefunder {
    private final FundingPledgeMapper pledgeMapper;
    private final NotificationService notifications;

    public FundingRefunder(FundingPledgeMapper pledgeMapper, NotificationService notifications) {
        this.pledgeMapper = pledgeMapper;
        this.notifications = notifications;
    }

    /** 펀딩의 결제 확정 후원 전부 환불. 환불한 건수 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int refundAll(FundingRow funding, LocalDateTime now, String title, String bodyPrefix) {
        return refund(funding, pledgeMapper.lockPledgedByFunding(funding.fundingId()), now, title, bodyPrefix);
    }

    /** 운행이 취소된 버스의 후원만 환불 */
    @Transactional(propagation = Propagation.MANDATORY)
    public int refundBuses(FundingRow funding, List<Long> busIds, LocalDateTime now, String title, String bodyPrefix) {
        if (busIds.isEmpty()) return 0;
        return refund(funding, pledgeMapper.lockPledgedByBuses(busIds), now, title, bodyPrefix);
    }

    private int refund(FundingRow funding, List<Backer> backers, LocalDateTime now, String title, String bodyPrefix) {
        if (backers.isEmpty()) return 0;
        int refunded = pledgeMapper.refundPledges(backers.stream().map(Backer::pledgeId).toList(), now);
        // 한 회원이 여러 건 후원했으면 알림은 한 번, 금액은 합쳐서
        Map<Long, Long> amountByMember = new LinkedHashMap<>();
        for (Backer backer : backers) amountByMember.merge(backer.memberId(), (long) backer.amount(), Long::sum);
        amountByMember.forEach((memberId, amount) -> notifications.notifyAfterCommit(memberId, NotificationType.FUNDING,
                title, bodyPrefix + " 후원금 " + FundingLinks.won(amount) + "은 환불돼요.",
                FundingLinks.myPledges()));
        return refunded;
    }
}
