package com.popcon.stay.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.stay.domain.StayReservation;
import com.popcon.stay.dto.StayDtos.BookingMember;
import com.popcon.stay.dto.StayDtos.MyReservationRow;
import com.popcon.stay.dto.StayDtos.NightPrice;
import com.popcon.stay.dto.StayDtos.ReservationNight;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * [B-04][B-05][B-06] 숙소 예약·취소·만료·리뷰.
 * 재고(room_inventory)는 AGENTS.md 4장 ② 조건부 UPDATE로만 바꾸고, 여러 날은 항상 날짜 오름차순으로 한 줄씩 잠근다.
 * 잠금 순서: 예약 행(stay_reservation) → 재고 행(날짜 오름차순). 새 예약은 재고 행만 잠근다.
 */
@Mapper
public interface StayReservationMapper {

    /** 회원 행을 잠그고(FOR UPDATE) 예약 가능 여부를 읽는다. 같은 회원의 동시 예약을 줄 세운다 */
    BookingMember lockBookingMember(@Param("memberId") long memberId);

    /** 아직 만료되지 않은 결제 대기(PENDING) 예약 수 */
    int countPendingReservations(@Param("memberId") long memberId, @Param("now") LocalDateTime now);

    /** 공개 중이거나 끝나지 않은 행사인지 (행사 연결 확인) */
    int countVisibleEvent(@Param("eventId") long eventId);

    /** ② 재고 차감: 남은 객실이 있을 때만 sold_qty + qty. 0이면 그날 재고 부족(또는 판매하지 않는 날) */
    int decreaseInventory(@Param("roomTypeId") long roomTypeId, @Param("stayDate") LocalDate stayDate,
                          @Param("qty") int qty);

    /** 재고 반환: sold_qty - qty. 0이면 데이터가 어긋난 것 */
    int returnInventory(@Param("roomTypeId") long roomTypeId, @Param("stayDate") LocalDate stayDate,
                        @Param("qty") int qty);

    /**
     * [checkIn, checkOut) 1박 가격. 재고를 차감한 뒤 같은 트랜잭션에서 부른다. 차감으로 잠근 행이라 다른 트랜잭션이
     * 바꾸지 못하지만, 최신 값을 읽으려면 호출하는 트랜잭션이 READ COMMITTED여야 한다 (REPEATABLE READ면 첫 읽기 때 스냅샷)
     */
    List<NightPrice> findNightPrices(@Param("roomTypeId") long roomTypeId, @Param("checkIn") LocalDate checkIn,
                                     @Param("checkOut") LocalDate checkOut);

    int insertReservation(StayReservation reservation);

    int insertItems(@Param("stayReservationId") long stayReservationId, @Param("roomTypeId") long roomTypeId,
                    @Param("qty") int qty, @Param("nights") List<NightPrice> nights);

    /** 본인 예약 (잠그지 않는다). 없거나 다른 회원의 예약이면 null */
    StayReservation findReservation(@Param("stayReservationId") long stayReservationId, @Param("memberId") long memberId);

    /** 회원 범위로 예약 행을 잠근다 (FOR UPDATE). memberId가 null이면 회원 조건 없이 (만료 스케줄러) */
    StayReservation lockReservation(@Param("stayReservationId") long stayReservationId,
                                    @Param("memberId") Long memberId);

    /** 날짜 오름차순 */
    List<ReservationNight> findNights(@Param("stayReservationId") long stayReservationId);

    int confirm(@Param("stayReservationId") long stayReservationId);

    /** PENDING·CONFIRMED → CANCELLED / EXPIRED */
    int close(@Param("stayReservationId") long stayReservationId, @Param("status") String status,
              @Param("now") LocalDateTime now);

    /** 결제 시간이 지난 결제 대기 예약 (결제가 진행 중이거나 승인된 예약은 빼고) */
    List<Long> findExpiredIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    String findStayName(@Param("stayId") long stayId);

    Long findStayOwner(@Param("stayId") long stayId);

    List<MyReservationRow> findMyReservations(@Param("memberId") long memberId, @Param("page") PageRequest page);

    long countMyReservations(@Param("memberId") long memberId);

    int insertReview(@Param("stayId") long stayId, @Param("stayReservationId") long stayReservationId,
                     @Param("memberId") long memberId, @Param("rating") int rating, @Param("content") String content);

    /** 보이는 리뷰로 평균 별점·리뷰 수를 다시 계산 */
    int refreshRating(@Param("stayId") long stayId);
}
