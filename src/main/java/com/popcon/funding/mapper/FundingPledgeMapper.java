package com.popcon.funding.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.funding.dto.FundingDtos.BackerRow;
import com.popcon.funding.dto.FundingDtos.PledgeView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [F] 후원과 수량. 리워드 수량·버스 좌석은 AGENTS.md 4장 ② 조건부 UPDATE 한 번으로만 잡고 돌려준다
 * (읽어서 자바에서 계산하고 저장하지 않는다). 반환 행 수가 0이면 수량 부족이다.
 */
@Mapper
public interface FundingPledgeMapper {

    record RewardRow(long rewardId, long fundingId, String name, int price, int totalQty, int soldQty,
                     int maxPerMember) {}

    record BusRow(long busId, long fundingId, String routeName, String status) {}

    record PledgeRow(long pledgeId, long fundingId, long rewardId, long memberId, Long busId, int qty, int amount,
                     String status, LocalDateTime holdExpiresAt) {}

    /** 환불·알림 대상 후원 */
    /** 환불할 결제 확정 후원. rewardId·qty는 환불 뒤 리워드 수량·버스 좌석을 돌려줄 때 쓴다 */
    record Backer(long pledgeId, long memberId, Long busId, int amount, long rewardId, int qty) {}

    final class NewPledge {
        public Long pledgeId;
        public final long fundingId;
        public final long rewardId;
        public final long memberId;
        public final Long busId;
        public final int qty;
        public final int amount;
        public final LocalDateTime holdExpiresAt;

        public NewPledge(long fundingId, long rewardId, long memberId, Long busId, int qty, int amount,
                         LocalDateTime holdExpiresAt) {
            this.fundingId = fundingId;
            this.rewardId = rewardId;
            this.memberId = memberId;
            this.busId = busId;
            this.qty = qty;
            this.amount = amount;
            this.holdExpiresAt = holdExpiresAt;
        }
    }

    /** 회원 행 잠금 (FOR UPDATE). 같은 회원의 동시 선점을 줄 세운다 (결제 대기 건수를 센 뒤 넣을 때까지). 없는 회원이면 null */
    Long lockMember(@Param("memberId") long memberId);

    /** 이 펀딩에서 회원의 아직 만료되지 않은 결제 대기(PENDING) 후원 수 */
    int countPendingPledges(@Param("memberId") long memberId, @Param("fundingId") long fundingId,
                            @Param("now") LocalDateTime now);

    RewardRow findReward(@Param("rewardId") long rewardId, @Param("fundingId") long fundingId);

    BusRow findBus(@Param("busId") long busId, @Param("fundingId") long fundingId);

    /** ② 리워드 수량 잡기 (선점 포함). 0이면 남은 수량 부족 */
    int reserveRewardQty(@Param("rewardId") long rewardId, @Param("fundingId") long fundingId,
                         @Param("qty") int qty);

    /** 선점 만료·후원 취소로 수량 반환. 음수가 되지 않게 조건을 건다 */
    int releaseRewardQty(@Param("rewardId") long rewardId, @Param("qty") int qty);

    /** ② 버스 좌석 잡기. 운행 확정·취소된 버스는 0 */
    int reserveBusSeats(@Param("busId") long busId, @Param("fundingId") long fundingId, @Param("qty") int qty);

    int releaseBusSeats(@Param("busId") long busId, @Param("qty") int qty);

    /** 이 리워드에서 회원이 이미 잡았거나 후원한 수량 (PENDING + PLEDGED) */
    int sumActiveQty(@Param("memberId") long memberId, @Param("rewardId") long rewardId);

    int insertPledge(NewPledge pledge);

    PledgeRow findPledge(@Param("pledgeId") long pledgeId, @Param("memberId") long memberId);

    PledgeRow findPledgeById(@Param("pledgeId") long pledgeId);

    /** 후원 행 잠금 (FOR UPDATE). 펀딩 행을 잠그는 흐름에서는 펀딩 행 다음에 부른다 */
    PledgeRow lockPledge(@Param("pledgeId") long pledgeId);

    /** [F] 결제 승인 반영: PENDING → PLEDGED (결제 중에는 만료하지 않으므로 만료 시각을 보지 않는다) */
    int markPledged(@Param("pledgeId") long pledgeId, @Param("now") LocalDateTime now);

    /** 결제 확정: 선점이 살아 있을 때만 PENDING → PLEDGED */
    int confirmPledge(@Param("pledgeId") long pledgeId, @Param("memberId") long memberId,
                      @Param("now") LocalDateTime now);

    /** 회원 취소: 읽었을 때 상태(expectedStatus) 그대로일 때만 CANCELLED */
    int cancelPledge(@Param("pledgeId") long pledgeId, @Param("memberId") long memberId,
                     @Param("expectedStatus") String expectedStatus, @Param("now") LocalDateTime now);

    /** 선점 만료: PENDING이고 만료 시각이 지났을 때만 EXPIRED */
    int expirePledge(@Param("pledgeId") long pledgeId, @Param("now") LocalDateTime now);

    /** 만료 시각이 지난 선점 (결제가 진행 중이거나 승인된 후원은 빼고) */
    List<Long> findExpiredPendingIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 결제 확정 후원을 pledge_id 오름차순으로 잠근다 (펀딩 행을 먼저 잠근 뒤에 부른다) */
    List<Backer> lockPledgedByFunding(@Param("fundingId") long fundingId);

    List<Backer> lockPledgedByBuses(@Param("busIds") List<Long> busIds);

    int refundPledges(@Param("pledgeIds") List<Long> pledgeIds, @Param("now") LocalDateTime now);

    List<Long> findPledgedMemberIds(@Param("fundingId") long fundingId);

    PledgeView findView(@Param("pledgeId") long pledgeId, @Param("memberId") long memberId,
                        @Param("now") LocalDateTime now);

    List<PledgeView> findMine(@Param("memberId") long memberId, @Param("now") LocalDateTime now,
                              @Param("page") PageRequest page);

    long countMine(@Param("memberId") long memberId);

    List<BackerRow> findBackers(@Param("fundingId") long fundingId, @Param("page") PageRequest page);

    long countBackers(@Param("fundingId") long fundingId);
}
