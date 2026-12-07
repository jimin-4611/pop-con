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
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPhase;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import com.popcon.orderpayment.service.PayableOrder;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * [F] 후원: 선점(PENDING) → 결제(결제 서버, payment.order_type = FUNDING) → 결제 확정(PLEDGED) → (마감 전) 취소.
 * 선점 만료는 스케줄러가 부른다. 결제가 진행 중이거나 승인된 결제 대기 후원은 만료·취소하지 않는다.
 * <ul>
 *   <li>리워드 수량·버스 좌석은 조건부 UPDATE 한 번으로 잡는다 (AGENTS.md 4장 ②). 반환 0이면 부족.</li>
 *   <li>잠금 순서: (선점만) member → funding → funding_pledge → funding_reward → funding_bus. 정산·결제 반영·취소·만료는
 *       funding을 FOR UPDATE로, 선점은 FOR SHARE로 먼저 잡는다. 선점이 후원 행을 넣을 때 외래 키 검사로 funding에
 *       공유 잠금이 걸리므로, 그 잠금을 맨 앞으로 당겨 정산(funding → bus → pledge)과 순서가 엇갈리지 않게 한다.</li>
 *   <li>선점 요청은 좌석·입장권과 같은 회원별 빈도 제한(Policy.HOLD_RATE_LIMIT_*)을 거치고, 회원 행을 잠근 뒤
 *       펀딩당 결제 대기 후원을 Policy.FUNDING_MAX_PENDING_PER_MEMBER건까지만 둔다.</li>
 *   <li>READ COMMITTED: 리워드 행 잠금을 기다린 뒤 1인 한도를 셀 때 앞 요청이 커밋한 후원이 보여야 하고,
 *       범위(갭) 잠금으로 정산과 교착이 나지 않게 하려고.</li>
 *   <li>금액은 서버가 리워드 가격 × 수량으로 다시 계산한다 (화면 금액을 믿지 않는다). 결제 서버도 이 금액으로 승인한다.</li>
 * </ul>
 * 결제 확정은 결제 결과 메시지(applyPaymentResult), 결제한 후원의 취소 환불은 payment_refund(CANCEL)로 한다.
 * 결제 서버가 없는 환경의 결제 건너뛰기(테스트)는 OrderPaymentService가 popcon.payment.allow-skip을 확인한 뒤
 * confirmWithoutPayment를 부른다.
 */
@Service
public class FundingPledgeService implements PayableOrder {
    private static final Logger log = LoggerFactory.getLogger(FundingPledgeService.class);

    private final FundingMapper fundingMapper;
    private final FundingPledgeMapper pledgeMapper;
    private final FundingMemberGuard guard;
    private final NotificationService notifications;
    private final OrderPaymentLedger payments;
    /** AGENTS.md 8장 선점 요청 제한 (회원당 10초에 5회). 좌석·입장권 선점과 같은 Redis 카운터를 쓴다 */
    private final BookingGuardRepository bookingGuard;
    private final Clock clock;

    @Autowired
    public FundingPledgeService(FundingMapper fundingMapper, FundingPledgeMapper pledgeMapper, FundingMemberGuard guard,
                                NotificationService notifications, OrderPaymentLedger payments,
                                BookingGuardRepository bookingGuard) {
        this(fundingMapper, pledgeMapper, guard, notifications, payments, bookingGuard, Clock.system(Policy.ZONE));
    }

    FundingPledgeService(FundingMapper fundingMapper, FundingPledgeMapper pledgeMapper, FundingMemberGuard guard,
                         NotificationService notifications, OrderPaymentLedger payments,
                         BookingGuardRepository bookingGuard, Clock clock) {
        this.fundingMapper = fundingMapper;
        this.pledgeMapper = pledgeMapper;
        this.guard = guard;
        this.notifications = notifications;
        this.payments = payments;
        this.bookingGuard = bookingGuard;
        this.clock = clock;
    }

    @Override
    public OrderPaymentType type() {
        return OrderPaymentType.FUNDING;
    }

    /** 후원 선점. 리워드 수량(과 버스 좌석)을 잡고 PENDING 후원을 만든다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PledgeView pledge(long memberId, long fundingId, PledgeRequest request) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (!bookingGuard.tryAcquireHoldRate(memberId, clock.millis())) {
            throw new FundingException(HttpStatus.TOO_MANY_REQUESTS,
                    "후원 요청이 너무 잦아요. " + Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        pledgeMapper.lockMember(memberId);
        guard.requireVerified(memberId);
        if (request == null || request.rewardId() == null) throw FundingException.badRequest("리워드를 골라 주세요.");
        if (request.qty() == null) throw FundingException.badRequest("후원 수량을 골라 주세요.");
        int qty = request.qty();
        if (qty < 1) throw FundingException.badRequest("후원 수량은 1개 이상 골라 주세요.");

        FundingRow funding = fundingMapper.lockByIdForShare(fundingId);
        if (funding == null || !FundingCodes.PUBLIC_DETAIL.contains(funding.status())) throw FundingException.notFound();
        if (funding.creatorMemberId() == memberId) {
            throw FundingException.forbidden("내가 연 펀딩에는 후원할 수 없어요.");
        }
        requireOngoing(funding, now);

        RewardRow reward = pledgeMapper.findReward(request.rewardId(), fundingId);
        if (reward == null) throw new FundingException(HttpStatus.NOT_FOUND, "리워드를 찾을 수 없어요.");
        if (qty > reward.maxPerMember()) {
            throw FundingException.badRequest("이 리워드는 한 사람당 " + reward.maxPerMember() + "개까지 후원할 수 있어요.");
        }
        boolean busFunding = FundingCodes.TYPE_BUS.equals(funding.typeCode());
        if (busFunding && request.busId() == null) throw FundingException.badRequest("탑승할 버스를 골라 주세요.");
        if (!busFunding && request.busId() != null) throw FundingException.badRequest("버스를 고를 수 없는 펀딩이에요.");
        long amount = (long) reward.price() * qty;
        if (amount > Integer.MAX_VALUE) throw FundingException.badRequest("후원 금액이 너무 커요.");
        // 회원 행을 잠근 뒤 센다 (같은 회원의 동시 선점이 둘 다 한도 아래로 보지 않게)
        if (pledgeMapper.countPendingPledges(memberId, fundingId, now) >= Policy.FUNDING_MAX_PENDING_PER_MEMBER) {
            throw FundingException.conflict("결제를 기다리는 후원이 " + Policy.FUNDING_MAX_PENDING_PER_MEMBER
                    + "건 있어요. 먼저 결제하거나 취소해 주세요.");
        }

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

    @Override
    @Transactional(readOnly = true)
    public OrderSnapshot findOrder(long memberId, long pledgeId) {
        PledgeRow pledge = pledgeMapper.findPledge(pledgeId, memberId);
        if (pledge == null) return null;
        OrderPhase phase = switch (pledge.status()) {
            case FundingCodes.PLEDGE_PENDING -> OrderPhase.PENDING;
            case FundingCodes.PLEDGE_PLEDGED -> OrderPhase.PAID;
            case FundingCodes.PLEDGE_EXPIRED -> OrderPhase.EXPIRED;
            default -> OrderPhase.CANCELLED;
        };
        return new OrderSnapshot(phase, pledge.status(), pledge.amount(), pledge.holdExpiresAt());
    }

    /**
     * 결제 결과 반영. 펀딩 행 → 후원 행 순서로 잠근 뒤 판단한다 (취소·정산과 같은 순서).
     * 승인: PENDING이면 모인 금액에 한 번 더하고 PLEDGED. 그새 모집이 끝났으면 후원을 닫고 수량을 돌려주며 환불을 남긴다.
     * 거절: PENDING이면 CANCELLED로 닫고 수량을 돌려준다.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void applyPaymentResult(long pledgeId, boolean approved) {
        LocalDateTime now = LocalDateTime.now(clock);
        PledgeRow first = pledgeMapper.findPledgeById(pledgeId);
        if (first == null) {
            log.error("[F] 결제 결과의 후원이 없음 pledgeId={}", pledgeId);
            return;
        }
        FundingRow funding = fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.lockPledge(pledgeId);
        boolean pending = FundingCodes.PLEDGE_PENDING.equals(pledge.status());
        if (!approved) {
            if (pending && pledgeMapper.cancelPledge(pledgeId, pledge.memberId(), pledge.status(), now) == 1) {
                release(pledge);
                log.info("[F] 결제 실패로 후원 선점 반환 pledgeId={}", pledgeId);
            }
            return;
        }
        if (FundingCodes.PLEDGE_PLEDGED.equals(pledge.status())) {
            log.info("[F] 이미 확정된 후원, 중복 메시지 무시 pledgeId={}", pledgeId);
            return;
        }
        if (pending && fundingMapper.addPledged(funding.fundingId(), pledge.amount(), now) == 1) {
            if (pledgeMapper.markPledged(pledgeId, now) == 0) {
                // 후원 행을 잠근 채 PENDING을 봤으므로 여기 오면 데이터 불일치다. 롤백 → 재시도 → DLQ
                throw new IllegalStateException("[F] 결제 확정할 후원 상태가 바뀜 pledgeId=" + pledgeId);
            }
            notifications.notifyAfterCommit(pledge.memberId(), NotificationType.FUNDING, "후원이 완료됐어요",
                    "'" + funding.title() + "' 펀딩에 " + FundingLinks.won(pledge.amount()) + "을 후원했어요.",
                    FundingLinks.myPledges());
            return;
        }
        // 승인은 됐는데 모집이 끝났거나(마감 정산) 후원이 이미 닫혔다 → 후원을 닫고 결제 금액을 돌려준다
        if (pending && pledgeMapper.cancelPledge(pledgeId, pledge.memberId(), pledge.status(), now) == 1) {
            release(pledge);
        }
        if (payments.requestRefund(OrderPaymentType.FUNDING, List.of(pledgeId), RefundReason.ORDER_VOID) > 0) {
            log.warn("[F] 승인된 결제의 후원을 확정하지 못해 환불 요청 pledgeId={} status={}", pledgeId, pledge.status());
            notifications.notifyAfterCommit(pledge.memberId(), NotificationType.FUNDING, "후원하지 못했어요",
                    "'" + funding.title() + "' 펀딩 모집이 끝나 후원이 취소됐어요. 결제한 "
                            + FundingLinks.won(pledge.amount()) + "은 환불돼요.",
                    FundingLinks.myPledges());
        }
    }

    /**
     * 결제 서버가 없는 환경의 결제 건너뛰기(테스트). 펀딩 행을 먼저 잠가서 버튼 연타·정산과 줄을 세운 뒤
     * 다시 읽은 상태로 판단한다. 이미 확정된 후원이면 그대로 둔다.
     */
    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void confirmWithoutPayment(long memberId, long pledgeId) {
        LocalDateTime now = LocalDateTime.now(clock);
        PledgeRow first = pledgeMapper.findPledge(pledgeId, memberId);
        if (first == null) throw new FundingException(HttpStatus.NOT_FOUND, "후원을 찾을 수 없어요.");
        FundingRow funding = fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.findPledge(pledgeId, memberId);
        if (FundingCodes.PLEDGE_PLEDGED.equals(pledge.status())) return;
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
    }

    /**
     * 마감 전 취소. 결제 대기는 수량만 돌려주고, 결제 확정은 모인 금액에서도 빼고 환불(payment_refund CANCEL)을 남긴다.
     * 결제가 진행 중인 결제 대기 후원은 취소하지 않는다 (돈이 나갔을 수 있다).
     * TODO(확인 필요): 취소 가능 기한(마감 n시간 전까지 등)이 설계서에 있으면 Policy에 넣는다. 지금은 마감 전까지.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PledgeView cancel(long memberId, long pledgeId) {
        LocalDateTime now = LocalDateTime.now(clock);
        PledgeRow first = pledgeMapper.findPledge(pledgeId, memberId);
        if (first == null) throw new FundingException(HttpStatus.NOT_FOUND, "후원을 찾을 수 없어요.");
        FundingRow funding = fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.lockPledge(pledgeId);
        String status = pledge.status();
        if (FundingCodes.PLEDGE_PENDING.equals(status) && payments.isPaymentActive(OrderPaymentType.FUNDING, pledgeId)) {
            throw FundingException.conflict("결제를 처리하고 있어요. 잠시 뒤 다시 확인해 주세요.");
        }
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
            payments.requestRefund(OrderPaymentType.FUNDING, List.of(pledgeId), RefundReason.CANCEL);
            notifications.notifyAfterCommit(memberId, NotificationType.FUNDING, "후원을 취소했어요",
                    "'" + funding.title() + "' 후원금 " + FundingLinks.won(pledge.amount()) + "은 환불돼요.",
                    FundingLinks.myPledges());
        }
        return pledgeMapper.findView(pledgeId, memberId, now);
    }

    /**
     * 선점 만료 (스케줄러). 이미 확정·취소됐거나 결제가 진행 중인 후원이면 false.
     * 정산(펀딩 → 버스 → 후원)과 엇갈려 교착하지 않게 펀딩 행부터 잠근다 (취소·결제 반영과 같은 순서).
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public boolean expire(long pledgeId, LocalDateTime now) {
        PledgeRow first = pledgeMapper.findPledgeById(pledgeId);
        if (first == null) return false;
        fundingMapper.lockById(first.fundingId());
        PledgeRow pledge = pledgeMapper.lockPledge(pledgeId);
        if (pledge == null || payments.isPaymentActive(OrderPaymentType.FUNDING, pledgeId)) return false;
        if (pledgeMapper.expirePledge(pledgeId, now) == 0) return false;
        release(pledge);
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
