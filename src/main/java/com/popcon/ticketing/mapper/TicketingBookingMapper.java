package com.popcon.ticketing.mapper;

import com.popcon.ticketing.dto.BookingDtos.SeatStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-06][T-07][T-08] 좌석 선점·예매 확정. 좌석은 항상 seat_id 오름차순으로 잠근다 (교착 방지) */
@Mapper
public interface TicketingBookingMapper {

    /** useWaitingRoom: false면 일반예매 (대기실 입장 확인 없이 바로 좌석을 고른다) */
    record BookingTicketing(long ticketingId, long eventId, long layoutId, LocalDateTime opensAt,
                            LocalDateTime closesAt, int maxPerMember, Long ownerMemberId,
                            LocalDateTime showStartsAt, boolean useWaitingRoom) {
        @org.apache.ibatis.annotations.AutomapConstructor
        public BookingTicketing {
        }

        /** 대기실 사용(티켓팅)으로 만든다 */
        public BookingTicketing(long ticketingId, long eventId, long layoutId, LocalDateTime opensAt,
                                LocalDateTime closesAt, int maxPerMember, Long ownerMemberId,
                                LocalDateTime showStartsAt) {
            this(ticketingId, eventId, layoutId, opensAt, closesAt, maxPerMember, ownerMemberId, showStartsAt, true);
        }
    }

    record LockedSeat(long seatId, String status, Long holdMemberId, LocalDateTime holdExpiresAt, int price) {}

    record LockedReservation(long reservationId, long memberId, long eventId, String status, int totalAmount) {}

    record ReservationView(long reservationId, String status, String paymentStatus, int totalAmount,
                           LocalDateTime holdExpiresAt) {}

    /** reservation insert 결과를 돌려받기 위한 파라미터 객체 */
    final class NewReservation {
        public Long reservationId;
        public final long memberId;
        public final long eventId;
        public final int totalAmount;

        public NewReservation(long memberId, long eventId, int totalAmount) {
            this.memberId = memberId;
            this.eventId = eventId;
            this.totalAmount = totalAmount;
        }
    }

    BookingTicketing findBookingTicketing(@Param("ticketingId") long ticketingId);

    List<SeatStatus> findSeatStatuses(@Param("layoutId") long layoutId, @Param("now") LocalDateTime now);

    /** 같은 회원의 동시 선점 요청을 줄 세워 매수 제한을 지킨다 */
    Long lockMember(@Param("memberId") long memberId);

    /** [T-06][T-20] 예매할 수 있는 회원인지 보는 값 (계정 상태, 이메일 인증). lockMember 뒤에 읽는다 */
    record BookingMember(long memberId, String status, boolean emailVerified) {}

    BookingMember findBookingMember(@Param("memberId") long memberId);

    /**
     * [T-06] 회원 행을 잠그면서(FOR UPDATE) 예매 가능 확인에 쓸 값을 같이 읽는다 (lockMember + findBookingMember 한 번에).
     * 없는 회원이면 null
     */
    BookingMember lockBookingMember(@Param("memberId") long memberId);

    /**
     * [T-06] 공통 규칙 4 보유 매수 합계를 한 문장으로: 확정·선점 + 받는 양도 + 그룹 예매 선택 + 당첨 좌석 + 구매권.
     * HoldingCountService.ownedSeats와 같은 값이다 (선점 트랜잭션의 DB 왕복을 줄이려고 따로 둔다). 회원 행을 잠근 뒤에 부른다
     */
    int countOwnedSeats(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 이 행사에서 회원이 이미 가진 매수 (선점 중 + 확정) */
    int countActiveSeats(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** [T-21] 이 행사에서 회원이 받기로 한(수락 대기·결제 중) 양도 매수 */
    int countIncomingTransfers(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** ① 비관적 락: seat_id 오름차순 SELECT ... FOR UPDATE */
    /** [T-08] 확정할 수 없는 승인 결제의 전액 환불 요청 (ORDER_VOID). @return 남긴 건수 (이미 있으면 0) */
    int insertVoidRefund(@Param("reservationId") long reservationId);

    /** [T-06] 선점용 잠금 (NOWAIT: 다른 요청이 잡고 있으면 바로 실패) */
    List<LockedSeat> lockSeats(@Param("layoutId") long layoutId, @Param("seatIds") List<Long> seatIds);

    /** [T-06] 선점 실패 안내용: 고른 좌석 중 이 회원이 이미 예매(확정)한 좌석 */
    List<Long> findMyConfirmedSeatIds(@Param("memberId") long memberId, @Param("layoutId") long layoutId,
                                      @Param("seatIds") List<Long> seatIds);

    /** [T-06] 대체 좌석 추천용 (잠금 없음) */
    List<com.popcon.ticketing.domain.SeatPosition> findSeatPositions(@Param("layoutId") long layoutId, @Param("seatIds") List<Long> seatIds);

    List<com.popcon.ticketing.domain.SeatPosition> findAvailableSeatsNear(@Param("layoutId") long layoutId, @Param("prices") List<Integer> prices,
                                              @Param("row") double row, @Param("column") double column,
                                              @Param("limit") int limit);

    int insertReservation(NewReservation reservation);

    int insertReservationItems(@Param("reservationId") long reservationId, @Param("eventId") long eventId,
                               @Param("layoutId") long layoutId, @Param("seats") List<LockedSeat> seats);

    int holdSeats(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                  @Param("expiresAt") LocalDateTime expiresAt);

    LockedReservation lockReservation(@Param("reservationId") long reservationId);

    LockedReservation lockReservationSkipLocked(@Param("reservationId") long reservationId);

    List<Long> findItemSeatIds(@Param("reservationId") long reservationId, @Param("itemStatus") String itemStatus);

    /** 예매 상세 좌석을 seat_id 오름차순으로 잠근다 */
    List<LockedSeat> lockSeatsByIds(@Param("seatIds") List<Long> seatIds);

    String findPaymentStatus(@Param("orderId") long orderId);

    /** 결제 시작 시 선점 연장. 아직 유효한 선점만 늘린다 */
    int extendHolds(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                    @Param("now") LocalDateTime now, @Param("expiresAt") LocalDateTime expiresAt);

    int bookSeats(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId);

    int releaseSeats(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId);

    /** [T-10] 판매 좌석을 AVAILABLE로. SeatReturnService만 부른다 */
    int returnBookedSeats(@Param("seatIds") List<Long> seatIds);

    LocalDateTime findShowStartsAtByEvent(@Param("eventId") long eventId);

    int updateItemStatus(@Param("reservationId") long reservationId, @Param("from") String from,
                         @Param("to") String to);

    int updateReservationStatus(@Param("reservationId") long reservationId, @Param("from") String from,
                                @Param("to") String to);

    /** [T-06] 결제가 시작되지 않은 같은 회원·행사의 선점 중 예매 (새로 선점할 때 푼다) */
    List<Long> findReleasablePendingIds(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 선점이 만료됐고 결제가 진행 중이 아닌 예매 (결제 결과가 불명확하면 재판매하지 않는다) */
    List<Long> findExpiredReservationIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    boolean isPaymentInProgress(@Param("orderId") long orderId);

    ReservationView findReservationView(@Param("reservationId") long reservationId,
                                        @Param("memberId") long memberId);

    /**
     * [T-06][T-07] 이 회차에서 내가 직접 선점한 결제 전·결제 중 예매 (가장 최근 한 건). 그룹 예매·구매권·당첨 좌석 예매는 뺀다.
     * holdExpiresAt: 아직 내 HOLD인 좌석 중 가장 이른 만료 시각 (없으면 null). paymentStarted: 결제 기록이 진행 중·승인
     */
    record ActiveHold(long reservationId, int totalAmount, LocalDateTime holdExpiresAt, boolean paymentStarted) {}

    ActiveHold findMyActiveHold(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** [W-04][L] 구매권·당첨 좌석으로 만든 예매인지 (그 화면에서 결제·포기한다) */
    boolean isOfferReservation(@Param("reservationId") long reservationId);
}
