package com.popcon.stay.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.AdminStayRow;
import com.popcon.stay.dto.StayDtos.EventPlace;
import com.popcon.stay.dto.StayDtos.InventoryRow;
import com.popcon.stay.dto.StayDtos.NearbyStay;
import com.popcon.stay.dto.StayDtos.PartnerReservationRow;
import com.popcon.stay.dto.StayDtos.PartnerStayRow;
import com.popcon.stay.dto.StayDtos.RegionOption;
import com.popcon.stay.dto.StayDtos.ReviewView;
import com.popcon.stay.dto.StayDtos.RoomAvailabilityRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** [B-01][B-02][B-03] 숙소 등록·심사·재고·공개 조회. 소유자 검증은 서비스가 하고, 수정 쿼리도 owner_member_id로 한 번 더 좁힌다 */
@Mapper
public interface StayMapper {

    int countActivePartner(@Param("memberId") long memberId, @Param("partnerType") String partnerType);

    Stay findById(@Param("stayId") long stayId);

    /** parentCode가 null이면 시·도 전체, 있으면 그 시·도의 시·군·구 */
    List<RegionOption> findRegions(@Param("parentCode") String parentCode);

    /** region 코드 확인 (level 1 = 시·도, 2 = 시·군·구) */
    int countRegion(@Param("regionCode") String regionCode, @Param("level") int level);

    /** 시·군·구 코드가 그 시·도 아래에 있는지 (1이면 맞음) */
    int countSigunguInSido(@Param("sigunguCode") String sigunguCode, @Param("sidoCode") String sidoCode);

    List<PartnerStayRow> findOwnerStays(@Param("ownerMemberId") long ownerMemberId);

    int insert(Stay stay);

    /**
     * ③ 낙관적 락: version이 같을 때만 고치고 version + 1. 0이면 다른 사람이 먼저 고친 것.
     * [B-01] reviewAgain이면 지금 APPROVED인 숙소를 PENDING(다시 심사)으로 돌린다. 다른 상태는 그대로
     */
    int update(@Param("stay") Stay stay, @Param("reviewAgain") boolean reviewAgain);

    /** DRAFT·REJECTED → PENDING */
    int submit(@Param("stayId") long stayId, @Param("ownerMemberId") long ownerMemberId);

    List<String> findImages(@Param("stayId") long stayId);

    int deleteImages(@Param("stayId") long stayId);

    int insertImages(@Param("stayId") long stayId, @Param("imageUrls") List<String> imageUrls);

    List<RoomType> findRoomTypes(@Param("stayId") long stayId, @Param("activeOnly") boolean activeOnly);

    RoomType findRoomType(@Param("stayId") long stayId, @Param("roomTypeId") long roomTypeId);

    int countActiveRoomTypes(@Param("stayId") long stayId);

    int insertRoomType(RoomType roomType);

    /**
     * fromDate(오늘) 이후 재고 중 예약된 객실 수(sold_qty)가 새 객실 수보다 많은 날이 있으면 바꾸지 않는다 (0 반환)
     */
    int updateRoomType(@Param("room") RoomType roomType, @Param("fromDate") LocalDate fromDate);

    /** fromDate 이후 재고의 판매 객실 수를 roomCount로 낮춘다. 이미 roomCount보다 많이 예약된 날은 건드리지 않는다 */
    int capInventory(@Param("roomTypeId") long roomTypeId, @Param("fromDate") LocalDate fromDate,
                     @Param("roomCount") int roomCount);

    // ===== [B-02] 재고 =====

    /** 없는 날짜만 새로 만든다. 있는 날짜는 건드리지 않는다 */
    int insertMissingInventory(@Param("roomTypeId") long roomTypeId, @Param("dates") List<LocalDate> dates,
                               @Param("totalQty") int totalQty, @Param("price") int price);

    /** 이미 예약된 객실 수가 새 수량 이하인 날짜만 바꾼다 (sold_qty가 total_qty 이하로 유지). 바뀐 날짜 수 */
    int updateInventory(@Param("roomTypeId") long roomTypeId, @Param("from") LocalDate from,
                        @Param("to") LocalDate to, @Param("totalQty") int totalQty, @Param("price") int price);

    List<InventoryRow> findInventory(@Param("roomTypeId") long roomTypeId, @Param("from") LocalDate from,
                                     @Param("to") LocalDate to);

    List<PartnerReservationRow> findStayReservations(@Param("stayId") long stayId, @Param("page") PageRequest page);

    long countStayReservations(@Param("stayId") long stayId);

    // ===== [B-01] 관리자 심사 =====

    List<AdminStayRow> findAdminPage(@Param("status") String status, @Param("page") PageRequest page);

    long countAdmin(@Param("status") String status);

    /** fromStatus 상태일 때만 바꾼다. 1이 아니면 이미 처리됨 */
    int changeStatus(@Param("stayId") long stayId, @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus, @Param("reason") String reason);

    // ===== [B-03] 공개 조회 =====

    /** 공개 중이거나 끝난 행사의 장소 좌표·지역. 행사가 없으면 null, 장소가 없으면 좌표·지역이 null */
    EventPlace findEventPlace(@Param("eventId") long eventId);

    /** minPrice는 fromDate~toDate(포함) 중 남은 객실이 있는 날의 가장 싼 1박 가격 (없으면 null) */
    List<NearbyStay> findNearbyByDistance(@Param("lat") BigDecimal lat, @Param("lng") BigDecimal lng,
                                          @Param("minLat") double minLat, @Param("maxLat") double maxLat,
                                          @Param("minLng") double minLng, @Param("maxLng") double maxLng,
                                          @Param("radiusKm") double radiusKm, @Param("limit") int limit,
                                          @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    /** sigunguCode가 있으면 시·군·구로, 없으면 시·도로 찾는다. minPrice는 findNearbyByDistance와 같다 */
    List<NearbyStay> findNearbyByRegion(@Param("sidoCode") String sidoCode, @Param("sigunguCode") String sigunguCode,
                                        @Param("limit") int limit,
                                        @Param("fromDate") LocalDate fromDate, @Param("toDate") LocalDate toDate);

    /** 판매 중인 객실 유형별로 [checkIn, checkOut) 재고를 모은다 */
    List<RoomAvailabilityRow> findAvailability(@Param("stayId") long stayId, @Param("checkIn") LocalDate checkIn,
                                               @Param("checkOut") LocalDate checkOut);

    List<ReviewView> findReviews(@Param("stayId") long stayId, @Param("page") PageRequest page);

    long countReviews(@Param("stayId") long stayId);
}
