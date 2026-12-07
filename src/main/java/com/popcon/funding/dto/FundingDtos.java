package com.popcon.funding.dto;

import com.popcon.common.constant.Policy;
import org.apache.ibatis.annotations.AutomapConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * [F] 펀딩 요청·응답 객체. 조회 레코드는 MyBatis가 SELECT 컬럼 순서대로 생성자에 넣는다 (컬럼 순서를 바꾸지 말 것).
 * 엔티티·DB 행을 화면에 그대로 내보내지 않고 이 레코드로 바꿔 넘긴다.
 */
public final class FundingDtos {

    private FundingDtos() {
    }

    // ===================== 공개 조회 =====================

    public record FundingTypeView(String typeCode, String name, String description) {}

    /**
     * 목록 카드. phase는 화면 표시 단계 (FundingCodes.PHASE_*, 그 밖에는 status 그대로).
     * pledgedAmount는 결제 확정(PLEDGED)된 후원 합계다.
     */
    public record FundingCard(long fundingId, String typeCode, String typeName, String title, String summary,
                              String imageUrl, int goalAmount, long pledgedAmount, int backerCount, int wishCount,
                              LocalDateTime startsAt, LocalDateTime endsAt, String status, String phase,
                              Long eventId, String eventTitle, String creatorNickname) {}

    public record RewardView(long rewardId, String name, String description, int price, int totalQty, int soldQty,
                             int maxPerMember) {}

    public record BusView(long busId, String routeName, String departurePlace, LocalDateTime departureAt,
                          LocalDateTime returnAt, int totalSeats, int soldSeats, int minPassengers, String status) {}

    public record AdView(String adPlace, LocalDate adStartsOn, LocalDate adEndsOn, String designUrl, String status) {}

    /** 상세. wished·mine은 로그인 회원 기준 (비회원이면 false). serverNow로 화면 카운트다운을 맞춘다 */
    public record FundingDetail(FundingCard funding, String description, List<RewardView> rewards,
                                List<BusView> buses, AdView ad, boolean wished, boolean mine,
                                LocalDateTime serverNow) {}

    /** 소식·응원 댓글. mine = 로그인 회원이 쓴 글 (삭제 버튼 표시용) */
    public record PostView(long postId, String postType, String authorNickname, String content,
                           LocalDateTime createdAt, boolean mine) {}

    // ===================== 후원 (유저) =====================

    /** 후원 선점 요청. 금액은 받지 않는다 (서버가 리워드 가격 × 수량으로 다시 계산) */
    public record PledgeRequest(Long rewardId, Long busId, Integer qty) {}

    /**
     * 내 후원 한 건. fundingPhase는 FundingCard.phase와 같은 규칙.
     * serverNow: 응답을 만든 서버 시각. 화면은 holdExpiresAt과의 차이로 결제 남은 시간을 센다 (공통 규칙 1)
     */
    public record PledgeView(long pledgeId, long fundingId, String fundingTitle, String imageUrl, String fundingPhase,
                             LocalDateTime fundingEndsAt, String rewardName, String busRouteName, int qty, int amount,
                             String status, LocalDateTime holdExpiresAt, LocalDateTime pledgedAt,
                             LocalDateTime createdAt, LocalDateTime cancelledAt, LocalDateTime serverNow) {

        /** MyBatis가 조회 컬럼으로 만드는 생성자. serverNow는 컬럼이 아니라 만든 시각으로 채운다 */
        @AutomapConstructor
        public PledgeView(long pledgeId, long fundingId, String fundingTitle, String imageUrl, String fundingPhase,
                          LocalDateTime fundingEndsAt, String rewardName, String busRouteName, int qty, int amount,
                          String status, LocalDateTime holdExpiresAt, LocalDateTime pledgedAt,
                          LocalDateTime createdAt, LocalDateTime cancelledAt) {
            this(pledgeId, fundingId, fundingTitle, imageUrl, fundingPhase, fundingEndsAt, rewardName, busRouteName,
                    qty, amount, status, holdExpiresAt, pledgedAt, createdAt, cancelledAt,
                    LocalDateTime.now(Policy.ZONE));
        }
    }

    public record PostForm(String content) {}

    // ===================== 관계자 =====================

    public record RewardForm(String name, String description, Integer price, Integer totalQty, Integer maxPerMember) {}

    public record BusForm(String routeName, String departurePlace, LocalDateTime departureAt, LocalDateTime returnAt,
                          Integer totalSeats, Integer minPassengers) {}

    public record AdForm(String adPlace, LocalDate adStartsOn, LocalDate adEndsOn, String designUrl) {}

    /**
     * 펀딩 등록·수정 요청. 수정할 때는 불러온 version을 그대로 돌려준다 (AGENTS.md 4장 ③ 낙관적 락).
     * 리워드·버스는 통째로 바꾼다 (모집 전이라 후원이 없다).
     */
    public record FundingForm(String typeCode, Long eventId, String title, String summary, String description,
                              String imageUrl, Integer goalAmount, LocalDateTime startsAt, LocalDateTime endsAt,
                              List<RewardForm> rewards, List<BusForm> buses, AdForm ad, Integer version) {}

    public record PartnerFundingRow(long fundingId, String typeCode, String typeName, String title, String status,
                                    String phase, int goalAmount, long pledgedAmount, int backerCount,
                                    LocalDateTime startsAt, LocalDateTime endsAt, String rejectReason,
                                    LocalDateTime createdAt) {}

    /** 관계자 수정 화면·관리자 심사 화면용 전체 내용 */
    public record FundingEditView(long fundingId, String typeCode, Long eventId, String eventTitle, String title,
                                  String summary, String description, String imageUrl, int goalAmount,
                                  long pledgedAmount, int backerCount, LocalDateTime startsAt, LocalDateTime endsAt,
                                  String status, String phase, String rejectReason, int version,
                                  String creatorNickname, List<RewardView> rewards, List<BusView> buses, AdView ad) {}

    /** 후원자 목록 (관계자). 개인정보는 닉네임만 보여 준다 */
    public record BackerRow(long pledgeId, String nickname, String rewardName, String busRouteName, int qty,
                            int amount, String status, LocalDateTime pledgedAt, LocalDateTime createdAt) {}

    public record SavedFunding(long fundingId, int version, String status) {}

    public record VersionRequest(Integer version) {}

    // ===================== 관리자 =====================

    public record AdminFundingRow(long fundingId, String typeName, String title, String summary,
                                  String creatorNickname, String eventTitle, int goalAmount, LocalDateTime startsAt,
                                  LocalDateTime endsAt, String status, String rejectReason, LocalDateTime createdAt,
                                  int rewardCount, int busCount) {}

    public record RejectRequest(String reason) {}
}
