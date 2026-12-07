package com.popcon.funding.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.funding.dto.FundingDtos.AdForm;
import com.popcon.funding.dto.FundingDtos.AdView;
import com.popcon.funding.dto.FundingDtos.AdminFundingRow;
import com.popcon.funding.dto.FundingDtos.BusForm;
import com.popcon.funding.dto.FundingDtos.BusView;
import com.popcon.funding.dto.FundingDtos.FundingCard;
import com.popcon.funding.dto.FundingDtos.FundingTypeView;
import com.popcon.funding.dto.FundingDtos.PartnerFundingRow;
import com.popcon.funding.dto.FundingDtos.RewardForm;
import com.popcon.funding.dto.FundingDtos.RewardView;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [F] 펀딩 본문·리워드·버스·광고·찜. 금액·건수 컬럼(pledged_amount, backer_count, wish_count)은 조건부 UPDATE로만 바꾼다.
 * 펀딩 행 잠금 순서: funding → funding_pledge → funding_reward → funding_bus (교착 방지).
 */
@Mapper
public interface FundingMapper {

    /** 회원 상태 (세션 값은 로그인 시점이라 DB로 다시 본다). organizer = 승인된 행사 주최 관계자 */
    record MemberState(String role, String status, boolean emailVerified, boolean organizer) {}

    /** funding 행 그대로 */
    record FundingRow(long fundingId, String typeCode, long creatorMemberId, Long eventId, String title,
                      int goalAmount, long pledgedAmount, int backerCount, LocalDateTime startsAt,
                      LocalDateTime endsAt, String status, int version) {}

    record EditRow(long fundingId, String typeCode, Long eventId, String eventTitle, String title, String summary,
                   String description, String imageUrl, int goalAmount, long pledgedAmount, int backerCount,
                   LocalDateTime startsAt, LocalDateTime endsAt, String status, String phase, String rejectReason,
                   int version, String creatorNickname, long creatorMemberId) {}

    /** insert 결과(생성 키)를 돌려받는 파라미터 객체 */
    final class NewFunding {
        public Long fundingId;
        public final long creatorMemberId;
        public final String typeCode;
        public final Long eventId;
        public final String title;
        public final String summary;
        public final String description;
        public final String imageUrl;
        public final int goalAmount;
        public final LocalDateTime startsAt;
        public final LocalDateTime endsAt;

        public NewFunding(long creatorMemberId, String typeCode, Long eventId, String title, String summary,
                          String description, String imageUrl, int goalAmount, LocalDateTime startsAt,
                          LocalDateTime endsAt) {
            this.creatorMemberId = creatorMemberId;
            this.typeCode = typeCode;
            this.eventId = eventId;
            this.title = title;
            this.summary = summary;
            this.description = description;
            this.imageUrl = imageUrl;
            this.goalAmount = goalAmount;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
        }
    }

    MemberState findMemberState(@Param("memberId") long memberId);

    // ----- 코드표·행사 -----

    List<FundingTypeView> findActiveTypes();

    int countActiveType(@Param("typeCode") String typeCode);

    /** 공개 중인 행사면 제목, 아니면 null */
    String findVisibleEventTitle(@Param("eventId") long eventId);

    // ----- 공개 조회 -----

    /** state: ALL / ONGOING / UPCOMING / CLOSED, sort: ENDING / LATEST / POPULAR (XML에서 허용 목록으로만 분기) */
    List<FundingCard> findPublicPage(@Param("typeCode") String typeCode, @Param("eventId") Long eventId,
                                     @Param("state") String state, @Param("sort") String sort,
                                     @Param("now") LocalDateTime now, @Param("page") PageRequest page);

    long countPublic(@Param("typeCode") String typeCode, @Param("eventId") Long eventId,
                     @Param("state") String state, @Param("now") LocalDateTime now);

    FundingCard findCard(@Param("fundingId") long fundingId, @Param("now") LocalDateTime now);

    String findDescription(@Param("fundingId") long fundingId);

    FundingRow findById(@Param("fundingId") long fundingId);

    /** ③ 낙관적 락 대신 상태 전이를 줄 세울 때 (정산·관계자 취소). 다른 잠금보다 먼저 잡는다 */
    FundingRow lockById(@Param("fundingId") long fundingId);

    /**
     * 후원 선점이 펀딩 행을 공유 잠금(FOR SHARE)으로 먼저 잡는다. 선점끼리는 막지 않고, 펀딩 행을 FOR UPDATE로 잡는
     * 정산·만료·결제 반영과는 같은 순서(펀딩 → 리워드 → 버스)로 줄을 선다
     */
    FundingRow lockByIdForShare(@Param("fundingId") long fundingId);

    EditRow findEditRow(@Param("fundingId") long fundingId, @Param("now") LocalDateTime now);

    List<RewardView> findRewards(@Param("fundingId") long fundingId);

    List<BusView> findBuses(@Param("fundingId") long fundingId);

    AdView findAd(@Param("fundingId") long fundingId);

    int countRewards(@Param("fundingId") long fundingId);

    int countBuses(@Param("fundingId") long fundingId);

    // ----- 관계자 등록·수정 -----

    int insertFunding(NewFunding funding);

    /** ③ 낙관적 락: version이 같고 고칠 수 있는 상태(DRAFT/REJECTED)일 때만. 0이면 다른 곳에서 먼저 고쳤거나 상태가 바뀐 것 */
    int updateFunding(@Param("fundingId") long fundingId, @Param("memberId") long memberId,
                      @Param("version") int version, @Param("typeCode") String typeCode,
                      @Param("eventId") Long eventId, @Param("title") String title, @Param("summary") String summary,
                      @Param("description") String description, @Param("imageUrl") String imageUrl,
                      @Param("goalAmount") int goalAmount, @Param("startsAt") LocalDateTime startsAt,
                      @Param("endsAt") LocalDateTime endsAt);

    int insertRewards(@Param("fundingId") long fundingId, @Param("rewards") List<RewardForm> rewards);

    int insertBuses(@Param("fundingId") long fundingId, @Param("buses") List<BusForm> buses);

    int insertAd(@Param("fundingId") long fundingId, @Param("ad") AdForm ad);

    int deleteRewards(@Param("fundingId") long fundingId);

    int deleteBuses(@Param("fundingId") long fundingId);

    int deleteAd(@Param("fundingId") long fundingId);

    int submit(@Param("fundingId") long fundingId, @Param("memberId") long memberId,
               @Param("version") int version, @Param("now") LocalDateTime now);

    int markCancelled(@Param("fundingId") long fundingId);

    List<PartnerFundingRow> findByCreator(@Param("memberId") long memberId, @Param("now") LocalDateTime now,
                                          @Param("page") PageRequest page);

    long countByCreator(@Param("memberId") long memberId);

    // ----- 관리자 심사 -----

    List<AdminFundingRow> findForReview(@Param("status") String status, @Param("page") PageRequest page);

    long countForReview(@Param("status") String status);

    int approve(@Param("fundingId") long fundingId, @Param("now") LocalDateTime now);

    int reject(@Param("fundingId") long fundingId, @Param("reason") String reason);

    // ----- 후원 금액 (조건부 UPDATE) -----

    /** 결제 확정: 모집 중(OPEN, 마감 전)일 때만 더한다. 0이면 모집이 끝난 것 */
    int addPledged(@Param("fundingId") long fundingId, @Param("amount") int amount, @Param("now") LocalDateTime now);

    /** 마감 전 후원 취소: 모집 중일 때만 뺀다. 0이면 모집이 끝나 취소할 수 없는 것 */
    int subtractPledged(@Param("fundingId") long fundingId, @Param("amount") int amount,
                        @Param("now") LocalDateTime now);

    // ----- 정산 -----

    List<Long> findDueFundingIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 마감된 OPEN 펀딩을 목표 달성 여부로 SUCCEEDED / FAILED로 바꾼다. 0이면 이미 정산된 것 */
    int closeFunding(@Param("fundingId") long fundingId, @Param("now") LocalDateTime now);

    /** 성공한 버스 펀딩: 최소 인원을 넘긴 버스는 CONFIRMED, 못 넘긴 버스는 CANCELLED */
    int settleBuses(@Param("fundingId") long fundingId);

    int cancelOpenBuses(@Param("fundingId") long fundingId);

    List<Long> findCancelledBusIds(@Param("fundingId") long fundingId);

    // ----- 찜 -----

    int insertWish(@Param("memberId") long memberId, @Param("fundingId") long fundingId);

    int deleteWish(@Param("memberId") long memberId, @Param("fundingId") long fundingId);

    int incrementWish(@Param("fundingId") long fundingId);

    int decrementWish(@Param("fundingId") long fundingId);

    int countWish(@Param("memberId") long memberId, @Param("fundingId") long fundingId);

    List<FundingCard> findWishedPage(@Param("memberId") long memberId, @Param("now") LocalDateTime now,
                                     @Param("page") PageRequest page);

    long countWished(@Param("memberId") long memberId);
}
