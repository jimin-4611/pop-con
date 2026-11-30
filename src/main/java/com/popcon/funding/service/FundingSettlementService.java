package com.popcon.funding.service;

import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [F] 마감 정산. 모집 종료 시각이 지난 OPEN 펀딩을 목표 달성이면 SUCCEEDED, 아니면 FAILED로 바꾼다.
 * <ul>
 *   <li>성공·실패 판정은 조건부 UPDATE 한 번(closeFunding)으로 한다. 여러 서버가 동시에 돌려도 한 번만 정산된다.</li>
 *   <li>그 UPDATE가 펀딩 행을 잠그므로 결제 확정·취소(먼저 펀딩 행을 잠금)와 줄을 선다.</li>
 *   <li>실패하면 결제 확정 후원을 모두 환불(REFUNDED). 결제 대기(PENDING)는 확정이 막히고 만료 스케줄러가 수량을 돌려준다.</li>
 *   <li>성공한 팬 버스 펀딩은 버스마다 최소 인원을 넘겼는지 보고 운행 확정·취소, 취소된 버스 후원은 환불.</li>
 * </ul>
 * TODO(확인 필요): 마감 뒤 환불이 생겨도 funding.pledged_amount(모인 금액)는 마감 시점 값으로 둔다.
 */
@Service
public class FundingSettlementService {
    private final FundingMapper mapper;
    private final FundingPledgeMapper pledgeMapper;
    private final FundingRefunder refunder;
    private final NotificationService notifications;

    public FundingSettlementService(FundingMapper mapper, FundingPledgeMapper pledgeMapper, FundingRefunder refunder,
                                    NotificationService notifications) {
        this.mapper = mapper;
        this.pledgeMapper = pledgeMapper;
        this.refunder = refunder;
        this.notifications = notifications;
    }

    /** 정산 결과 상태 (SUCCEEDED / FAILED). 이미 정산됐거나 아직 마감 전이면 null */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public String settle(long fundingId, LocalDateTime now) {
        if (mapper.closeFunding(fundingId, now) == 0) return null;
        FundingRow funding = mapper.findById(fundingId);
        String quoted = "'" + funding.title() + "'";
        if (FundingCodes.FAILED.equals(funding.status())) {
            mapper.cancelOpenBuses(fundingId);
            refunder.refundAll(funding, now, "펀딩이 목표에 못 미쳐 종료됐어요", quoted + " 펀딩이 목표 금액을 채우지 못했어요.");
            notifications.notifyAfterCommit(funding.creatorMemberId(), NotificationType.FUNDING,
                    "펀딩이 목표에 못 미쳐 종료됐어요",
                    quoted + " 모인 금액 " + FundingLinks.won(funding.pledgedAmount()) + " / 목표 "
                            + FundingLinks.won(funding.goalAmount()) + ". 후원금은 모두 환불돼요.",
                    FundingLinks.partner());
            return FundingCodes.FAILED;
        }

        if (FundingCodes.TYPE_BUS.equals(funding.typeCode())) {
            mapper.settleBuses(fundingId);
            List<Long> cancelledBuses = mapper.findCancelledBusIds(fundingId);
            refunder.refundBuses(funding, cancelledBuses, now, "버스 운행이 취소됐어요",
                    quoted + " 버스가 최소 인원을 채우지 못해 운행하지 않아요.");
        }
        // 후원자 수만큼 알림이 나가므로 한 묶음으로 저장한다 (커밋 뒤 한 트랜잭션, 여러 행 INSERT)
        String succeeded = quoted + " 펀딩이 " + FundingLinks.won(funding.pledgedAmount()) + "을 모아 성공적으로 마감됐어요.";
        notifications.notifyAllAfterCommit(pledgeMapper.findPledgedMemberIds(fundingId).stream()
                .map(memberId -> new NotificationService.Notice(memberId, NotificationType.FUNDING,
                        "후원한 펀딩이 목표를 달성했어요", succeeded, FundingLinks.detail(fundingId)))
                .toList());
        notifications.notifyAfterCommit(funding.creatorMemberId(), NotificationType.FUNDING, "펀딩이 성공했어요",
                quoted + " 펀딩이 목표를 달성했어요. 모인 금액 " + FundingLinks.won(funding.pledgedAmount()) + ".",
                FundingLinks.partner());
        return FundingCodes.SUCCEEDED;
    }
}
