package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.dto.FundingDtos.PledgeRequest;
import com.popcon.funding.dto.FundingDtos.PledgeView;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPledgeMapper.BusRow;
import com.popcon.funding.mapper.FundingPledgeMapper.NewPledge;
import com.popcon.funding.mapper.FundingPledgeMapper.PledgeRow;
import com.popcon.funding.mapper.FundingPledgeMapper.RewardRow;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * [F] 후원: 선점(PENDING) → 결제 확정(PLEDGED) → (마감 전) 취소. 선점 만료는 스케줄러가 부른다.
 * <ul>
 *   <li>리워드 수량·버스 좌석은 조건부 UPDATE 한 번으로 잡는다 (AGENTS.md 4장 ②). 반환 0이면 부족.</li>
 *   <li>잠금 순서: funding → funding_pledge → funding_reward → funding_bus. 선점만 funding을 잠그지 않는다.</li>
 *   <li>READ COMMITTED: 리워드 행 잠금을 기다린 뒤 1인 한도를 셀 때 앞 요청이 커밋한 후원이 보여야 하고,
 *       범위(갭) 잠금으로 정산과 교착이 나지 않게 하려고.</li>
 *   <li>금액은 서버가 리워드 가격 × 수량으로 다시 계산한다 (화면 금액을 믿지 않는다).</li>
 * </ul>
 * TODO(확인 필요): 결제 서버(payment.order_type)에 FUNDING이 없어 결제는 테스트 확정 API(confirmTestPayment)로 대신한다.
 * 결제 서버 연동 뒤에는 결제 결과 메시지에서 confirm을 부르고, 이 API는 popcon.funding.test-payment=false로 끈다.
 */
@Service
public class FundingPledgeService {
    private final FundingMapper fundingMapper;
    private final FundingPledgeMapper pledgeMapper;
    private final FundingMemberGuard guard;
    private final NotificationService notifications;
    private final Clock clock;
    private final boolean testPaymentEnabled;

    @Autowired
    public FundingPledgeService(FundingMapper fundingMapper, FundingPledgeMapper pledgeMapper, FundingMemberGuard guard,
                                NotificationService notifications,
                                @Value("${popcon.funding.test-payment:true}") boolean testPaymentEnabled) {
        this(fundingMapper, pledgeMapper, guard, notifications, Clock.system(Policy.ZONE), testPaymentEnabled);
    }

    FundingPledgeService(FundingMapper fundingMapper, FundingPledgeMapper pledgeMapper, FundingMemberGuard guard,
                         NotificationService notifications, Clock clock, boolean testPaymentEnabled) {
        this.fundingMapper = fundingMapper;
        this.pledgeMapper = pledgeMapper;
        this.guard = guard;
        this.notifications = notifications;
        this.clock = clock;
        this.testPaymentEnabled = testPaymentEnabled;
    }

    /** 후원 선점. 리워드 수량(과 버스 좌석)을 잡고 PENDING 후원을 만든다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PledgeView pledge(long memberId, long fundingId, PledgeRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        guard.requireVerified(memberId);
        if (request == null || request.rewardId() == null) throw FundingException.badRequest("리워드를 골라 주세요.");
        int qty = request.qty() == null ? 1 : request.qty();

        FundingRow funding = fundingMapper.findById(fundingId);
        if (funding == null || !FundingCodes.PUBLIC_DETAIL.contains(funding.status())) throw FundingException.notFound();
        if (funding.creatorMemberId() == memberId) {
            throw FundingException.forbidden("내가 연 펀딩에는 후원할 수 없어요.");
        }
        requireOngoing(funding, now);

        RewardRow reward = pledgeMapper.findReward(request.rewardId(), fundingId);
        if (reward == null) throw new FundingException(HttpStatus.NOT_FOUND, "리워드를 찾을 수 없어요.");
        if (qty < 1 || qty > reward.maxPerMember()) {
            throw FundingException.badRequest("이 리워드는 한 사람당 " + reward.maxPerMember() + "개까지 후원할 수 있어요.");
        }
        boolean busFunding = FundingCodes.TYPE_BUS.equals(funding.typeCode());
        if (busFunding && request.busId() == null) throw FundingException.badRequest("탑승할 버스를 골라 주세요.");
        if (!busFunding && request.busId() != null) throw FundingException.badRequest("버스를 고를 수 없는 펀딩이에요.");
        long amount = (long) reward.price() * qty;
        if (amount > Integer.MAX_VALUE) throw FundingException.badRequest("후원 금액이 너무 커요.");

        // ② 조건부 UPDATE 한 번. 이 행 잠금이 같은 리워드의 동시 선점을 줄 세운다
        if (pledgeMapper.reserveRewardQty(reward.rewardId(), fundingId, qty) == 0) {
            throw FundingException.conflict("남은 리워드 수량이 부족해요.");
        }
        int held = pledgeMapper.sumActiveQty(memberId, reward.rewardId());
        if (held + qty > reward.maxPerMember()) {
            throw FundingException.conflict("이 리워드는 한 사람당 " + reward.maxPerMember() + "개까지예요. (이미 "
                    + held + "개 후원·결제 대기 중)");
        }
        if (busFunding) {
            BusRow bus = pledgeMapper.findBus(request.busId(), fundingId);
            if (bus == null) throw new FundingException(HttpStatus.NOT_FOUND, "버스를 찾을 수 없어요.");
            if (pledgeMapper.reserveBusSeats(bus.busId(), fundingId, qty) == 0) {
                throw FundingException.conflict("'" + bus.routeName() + "' 버스 좌석이 부족해요.");
            }
        }
        NewPledge pledge = new NewPledge(fundingId, reward.rewardId(), memberId, request.busId(), qty, (int) amount,
                now.plusMinutes(Policy.FUNDING_PLEDGE_HOLD_MINUTES));
        pledgeMapper.insertPledge(pledge);
        return pledgeMapper.findView(pledge.pledgeId, memberId, now);
    }

    /**
     * 테스트 결제 확정 (PG 테스트 모드 대용). 펀딩 행을 먼저 잠가서 버튼 연타·정산과 줄을 세운 뒤
     * 다시 읽은 상태로 판단한다. 이미 확정된 후원이면 그대로 돌려준다.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PledgeView confirmTestPayment(long memberId, long pledgeId) {
        if (!testPaymentEnabled) throw FundingException.forbidden("이 환경에서는 테스트 결제를 쓸 수 없어요.");
        LocalDateTime now = LocalDateTime.now(clock);
        PledgeRow first = pledgeMapper.findPledge(pledgeId, memberId);
        if (first == null) throw new FundingException(HttpStatus.NOT_FOUND, "후원을 찾을 수 없어요.");
        FundingRow funding = fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.findPledge(pledgeId, memberId);
        if (FundingCodes.PLEDGE_PLEDGED.equals(pledge.status())) return pledgeMapper.findView(pledgeId, memberId, now);
        if (!FundingCodes.PLEDGE_PENDING.equals(pledge.status())) {
            throw FundingException.conflict("결제할 수 없는 후원이에요. 다시 후원해 주세요.");
        }
        if (!pledge.holdExpiresAt().isAfter(now)) throw FundingException.conflict("결제 시간이 지났어요. 다시 후원해 주세요.");
        if (fundingMapper.addPledged(funding.fundingId(), pledge.amount(), now) == 0) {
            throw FundingException.conflict("모집이 끝난 펀딩이에요.");
        }
        if (pledgeMapper.confirmPledge(pledgeId, memberId, now) == 0) {
            throw FundingException.conflict("결제 시간이 지났어요. 다시 후원해 주세요.");
        }
        notifications.notifyAfterCommit(memberId, NotificationType.FUNDING, "후원이 완료됐어요",
                "'" + funding.title() + "' 펀딩에 " + FundingLinks.won(pledge.amount()) + "을 후원했어요.",
                FundingLinks.myPledges());
        return pledgeMapper.findView(pledgeId, memberId, now);
    }

    /**
     * 마감 전 취소. 결제 대기는 수량만 돌려주고, 결제 확정은 모인 금액에서도 뺀다.
     * TODO(확인 필요): 실제 PG 환불(payment_refund)은 결제 서버 FUNDING 연동 뒤에 붙인다. 지금은 상태만 CANCELLED.
     * TODO(확인 필요): 취소 가능 기한(마감 n시간 전까지 등)이 설계서에 있으면 Policy에 넣는다. 지금은 마감 전까지.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PledgeView cancel(long memberId, long pledgeId) {
        LocalDateTime now = LocalDateTime.now(clock);
        PledgeRow first = pledgeMapper.findPledge(pledgeId, memberId);
        if (first == null) throw new FundingException(HttpStatus.NOT_FOUND, "후원을 찾을 수 없어요.");
        FundingRow funding = fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.findPledge(pledgeId, memberId);
        String status = pledge.status();
        if (FundingCodes.PLEDGE_PLEDGED.equals(status)) {
            if (fundingMapper.subtractPledged(funding.fundingId(), pledge.amount(), now) == 0) {
                throw FundingException.conflict("모집이 끝나 후원을 취소할 수 없어요.");
            }
        } else if (!FundingCodes.PLEDGE_PENDING.equals(status)) {
            throw FundingException.conflict("이미 취소됐거나 끝난 후원이에요.");
        }
        if (pledgeMapper.cancelPledge(pledgeId, memberId, status, now) == 0) {
            throw FundingException.conflict("후원 상태가 바뀌었어요. 다시 확인해 주세요.");
        }
        release(pledge);
        if (FundingCodes.PLEDGE_PLEDGED.equals(status)) {
            notifications.notifyAfterCommit(memberId, NotificationType.FUNDING, "후원을 취소했어요",
                    "'" + funding.title() + "' 후원금 " + FundingLinks.won(pledge.amount()) + "은 환불돼요.",
                    FundingLinks.myPledges());
        }
        return pledgeMapper.findView(pledgeId, memberId, now);
    }

    /** 선점 만료 (스케줄러). 이미 확정·취소된 후원이면 false */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expire(long pledgeId, LocalDateTime now) {
        if (pledgeMapper.expirePledge(pledgeId, now) == 0) return false;
        release(pledgeMapper.findPledgeById(pledgeId));
        return true;
    }

    public PageResponse<PledgeView> myPledges(long memberId, PageRequest page) {
        LocalDateTime now = LocalDateTime.now(clock);
        return new PageResponse<>(pledgeMapper.findMine(memberId, now, page), pledgeMapper.countMine(memberId), page);
    }

    public PledgeView myPledge(long memberId, long pledgeId) {
        PledgeView view = pledgeMapper.findView(pledgeId, memberId, LocalDateTime.now(clock));
        if (view == null) throw new FundingException(HttpStatus.NOT_FOUND, "후원을 찾을 수 없어요.");
        return view;
    }

    public boolean isTestPaymentEnabled() {
        return testPaymentEnabled;
    }

    /** 리워드 → 버스 순서로 돌려준다 (잡을 때와 같은 순서) */
    private void release(PledgeRow pledge) {
        pledgeMapper.releaseRewardQty(pledge.rewardId(), pledge.qty());
        if (pledge.busId() != null) pledgeMapper.releaseBusSeats(pledge.busId(), pledge.qty());
    }

    static void requireOngoing(FundingRow funding, LocalDateTime now) {
        if (!FundingCodes.OPEN.equals(funding.status()) || !funding.endsAt().isAfter(now)) {
            throw FundingException.conflict("모집이 끝난 펀딩이에요.");
        }
        if (funding.startsAt().isAfter(now)) throw FundingException.conflict("아직 모집이 시작되지 않았어요.");
    }
}
