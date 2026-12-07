package com.popcon.waitlist.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [W-01][W-03][W-07] 취소표 대기열 (waitlist, waitlist_grade, waitlist_offer).
 * 회차 = 행사(event_id), 등급 = 좌석 가격(layout_seat.price). 04-extension-schema.sql 머리말 참고.
 * 잠금 순서: 예매 → 좌석(seat_id 오름차순) → 구매권 → 대기. 대기 상태는 조건부 UPDATE로만 바꾼다.
 */
@Mapper
public interface WaitlistMapper {

    /** 대기열·추첨이 보는 티켓팅 정보. 행사 상태는 거르지 않는다 (서비스에서 판단) */
    /** roundNo: [P][T] 회차 번호 (회차가 없는 단일 공연이면 null) */
    record SaleTicketing(long ticketingId, long eventId, long layoutId, String title, String eventStatus,
                         LocalDateTime opensAt, LocalDateTime closesAt, int maxPerMember, Long ownerMemberId,
                         LocalDateTime showStartsAt, Integer roundNo) {}

    /**
     * 등급(가격)별 좌석 수. holding = 일반 선점(HOLD 중 구매권·당첨 좌석이 아닌 것),
     * offered = 구매권·당첨 좌석으로 잡혀 있는 HOLD
     */
    record TierCount(int price, int total, int available, int holding, int offered) {}

    /** 회원 상태 (정지·이메일 인증·대기 신청 제한) */
    record MemberGate(long memberId, String status, boolean emailVerified, LocalDateTime waitlistBannedUntil) {}

    record WaitlistRow(long waitlistId, long eventId, long memberId, int qty, String status,
                       LocalDateTime createdAt) {}

    record GradeRow(long waitlistId, int price) {}

    /** 배정 대상 대기자 (정상 계정만, 신청 순) */
    record Waiter(long waitlistId, long memberId, int qty) {}

    record OfferRow(long offerId, long waitlistId, long eventId, long memberId, long seatId, String status,
                    LocalDateTime expiresAt, int issuedHour, Long reservationId, LocalDateTime createdAt) {}

    record NewOffer(long waitlistId, long eventId, long memberId, long seatId, LocalDateTime expiresAt,
                    int issuedHour) {}

    record MyWaitlistRow(long waitlistId, long eventId, long ticketingId, String title, String venue,
                         LocalDateTime showStartsAt, int qty, String status, LocalDateTime createdAt,
                         LocalDateTime closedAt, Integer roundNo) {}

    record OfferView(long offerId, long waitlistId, long seatId, String seatName, int price, String status,
                     LocalDateTime expiresAt, Long reservationId) {}

    /** insert 결과 ID를 받기 위한 파라미터 객체 */
    final class NewWaitlist {
        public Long waitlistId;
        public final long eventId;
        public final long memberId;
        public final int qty;

        public NewWaitlist(long eventId, long memberId, int qty) {
            this.eventId = eventId;
            this.memberId = memberId;
            this.qty = qty;
        }
    }

    SaleTicketing findTicketing(@Param("ticketingId") long ticketingId);

    SaleTicketing findTicketingByEvent(@Param("eventId") long eventId);

    /** 회차 단위 한 번 조회 (좌석마다 조회하지 않는다) */
    List<TierCount> findTierCounts(@Param("layoutId") long layoutId);

    MemberGate findMemberGate(@Param("memberId") long memberId);

    WaitlistRow findActive(@Param("memberId") long memberId, @Param("eventId") long eventId);

    WaitlistRow findById(@Param("waitlistId") long waitlistId);

    int insertWaitlist(NewWaitlist waitlist);

    int insertGrades(@Param("waitlistId") long waitlistId, @Param("prices") List<Integer> prices);

    List<GradeRow> findGrades(@Param("waitlistIds") List<Long> waitlistIds);

    /** 내 앞에 기다리는 사람 수 (WAITING, 신청 순) */
    int countAhead(@Param("eventId") long eventId, @Param("waitlistId") long waitlistId);

    int countWaiting(@Param("eventId") long eventId);

    boolean hasWaiting(@Param("eventId") long eventId);

    /** 본인 취소. WAITING일 때만 */
    int cancelWaiting(@Param("waitlistId") long waitlistId, @Param("memberId") long memberId,
                      @Param("now") LocalDateTime now);

    /** 공통 규칙 5: 대기 중인 회차를 직접 예매하면 대기 자동 취소 */
    int cancelWaitingOfMember(@Param("memberId") long memberId, @Param("eventId") long eventId,
                              @Param("now") LocalDateTime now);

    /** 상태 전이 (조건부 UPDATE). 0이면 다른 요청이 먼저 바꾼 것 */
    int updateStatus(@Param("waitlistId") long waitlistId, @Param("from") String from, @Param("to") String to,
                     @Param("now") LocalDateTime now);

    List<Waiter> findWaitingQueue(@Param("eventId") long eventId, @Param("limit") int limit);

    int insertOffers(@Param("offers") List<NewOffer> offers);

    /** 구매권 좌석을 대기자 HOLD로 바꾼다. 반환 중인 좌석(HOLD·BOOKED)만 */
    int holdSeatsForOffer(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                          @Param("expiresAt") LocalDateTime expiresAt);

    /** 같은 회원의 HOLD 만료 시각만 바꾼다 (결제 실패 등으로 돌아온 구매권 좌석을 구매권 만료 시각까지 다시 잡을 때) */
    int resetHoldExpiry(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                        @Param("expiresAt") LocalDateTime expiresAt);

    List<OfferRow> findActiveOffersBySeats(@Param("seatIds") List<Long> seatIds);

    List<OfferRow> findOffersByWaitlist(@Param("waitlistId") long waitlistId);

    /** 유효한 구매권을 seat_id 오름차순으로 잠근다 (좌석을 먼저 잠근 뒤 부른다) */
    List<OfferRow> lockActiveOffers(@Param("waitlistId") long waitlistId);

    int closeOffers(@Param("offerIds") List<Long> offerIds, @Param("to") String to, @Param("now") LocalDateTime now);

    int setOfferReservation(@Param("offerIds") List<Long> offerIds, @Param("reservationId") long reservationId);

    /** [T-08] 예매 확정 후: 그 예매로 산 구매권 */
    List<OfferRow> findOffersByReservation(@Param("reservationId") long reservationId);

    int countActiveOffers(@Param("waitlistId") long waitlistId);

    int countPurchasedOffers(@Param("waitlistId") long waitlistId);

    /** 공통 규칙 4: 아직 예매(PENDING)로 만들지 않은 유효 구매권 매수 */
    int countUnreservedOffers(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 만료 시각이 지난 구매권이 있는 대기. 결제를 시작한 예매(PENDING)가 있으면 선점 만료 정리(T-06)가 맡으므로 뺀다 */
    List<Long> findExpiredOfferWaitlists(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** [W-07] 최근 만료 횟수 (대기 1건 = 1회). 23~08시 발급분 제외 */
    int countSanctionExpiries(@Param("memberId") long memberId, @Param("since") LocalDateTime since,
                              @Param("fromHour") int fromHour, @Param("toHour") int toHour);

    int banWaitlist(@Param("memberId") long memberId, @Param("until") LocalDateTime until);

    /** [공통 규칙 7] 판매 종료된 회차의 대기 */
    List<WaitlistRow> findWaitingToClose(@Param("now") LocalDateTime now, @Param("limit") int limit);

    List<MyWaitlistRow> findMine(@Param("memberId") long memberId, @Param("limit") int limit);

    List<OfferView> findOfferViews(@Param("waitlistIds") List<Long> waitlistIds);

    String findReservationStatus(@Param("reservationId") long reservationId);

    /** [W-04][L-04] 좌석을 잠근 뒤에 보게 된 예매를 기다리지 않고 잠근다. 다른 트랜잭션이 잡고 있으면 바로 실패한다 */
    String lockReservationStatusNowait(@Param("reservationId") long reservationId);

    /** [L] 이 회차의 추첨 상태 (추첨 판매가 아니면 null). 추첨 회차는 추첨이 끝난 뒤에만 대기 신청을 받는다 */
    String findLotteryStatus(@Param("eventId") long eventId);
}
