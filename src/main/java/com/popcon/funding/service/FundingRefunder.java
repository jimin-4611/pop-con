package com.popcon.funding.service;

import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPledgeMapper.Backer;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * [F] 펀딩 실패·취소, 버스 운행 취소 때 결제 확정 후원을 REFUNDED로 바꾸고 후원자에게 알린다.
 * 호출하는 서비스 트랜잭션 안에서만 쓴다 (펀딩 행을 먼저 잠근 뒤). 알림은 커밋 후에 저장된다 (공통 규칙 9).
 * 환불한 후원의 리워드 수량·버스 좌석은 돌려준다 (판매 수가 환불 뒤에도 남지 않게).
 * 결제 서버로 결제한 후원은 같은 트랜잭션에 전액 환불 요청(payment_refund FUNDING_FAIL)을 남기고, 결제 서버 환불 처리기가 PG에 취소한다.
 */
@Service
public class FundingRefunder {
    private final FundingPledgeMapper pledgeMapper;
    private final NotificationService notifications;
    private final OrderPaymentLedger payments;

    public FundingRefunder(FundingPledgeMapper pledgeMapper, NotificationService notifications,
                           OrderPaymentLedger payments) {
        this.pledgeMapper = pledgeMapper;
        this.notifications = notifications;
        this.payments = payments;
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
        List<Long> pledgeIds = backers.stream().map(Backer::pledgeId).toList();
        int refunded = pledgeMapper.refundPledges(pledgeIds, now);
        returnQuantities(backers);
        payments.requestRefund(OrderPaymentType.FUNDING, pledgeIds, RefundReason.FUNDING_FAIL);
        // 한 회원이 여러 건 후원했으면 알림은 한 번, 금액은 합쳐서
        Map<Long, Long> amountByMember = new LinkedHashMap<>();
        for (Backer backer : backers) amountByMember.merge(backer.memberId(), (long) backer.amount(), Long::sum);
        amountByMember.forEach((memberId, amount) -> notifications.notifyAfterCommit(memberId, NotificationType.FUNDING,
                title, bodyPrefix + " 후원금 " + FundingLinks.won(amount) + "은 환불돼요.",
                FundingLinks.myPledges()));
        return refunded;
    }

    /**
     * 환불한 후원의 리워드 수량·버스 좌석을 돌려준다 (만료·취소와 같은 조건부 UPDATE). 후원 행은 이미 잠겨 있다.
     * 잠금 순서는 선점과 같게 리워드 → 버스, 같은 종류끼리는 ID 오름차순 (교착 방지)
     */
    private void returnQuantities(List<Backer> backers) {
        Map<Long, Integer> rewardQty = new TreeMap<>();
        Map<Long, Integer> busSeats = new TreeMap<>();
        for (Backer backer : backers) {
            rewardQty.merge(backer.rewardId(), backer.qty(), Integer::sum);
            if (backer.busId() != null) busSeats.merge(backer.busId(), backer.qty(), Integer::sum);
        }
        rewardQty.forEach(pledgeMapper::releaseRewardQty);
        busSeats.forEach(pledgeMapper::releaseBusSeats);
    }
}
