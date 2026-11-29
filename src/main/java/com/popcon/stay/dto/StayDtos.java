package com.popcon.stay.dto;

import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** [B-01~B-06] 숙소 요청/응답. 매퍼 결과 레코드는 생성자 순서대로 컬럼을 고른다 (null이 올 수 있는 칸은 객체 타입) */
public final class StayDtos {

    private StayDtos() {
    }

    // ===== [B-01] 숙소 등록 (관계자) =====

    /** 수정할 때는 version을 같이 보낸다 (낙관적 락) */
    public record StayRequest(String name, String stayType, String description, String address,
                              String sidoCode, String sigunguCode, BigDecimal lat, BigDecimal lng, String phone,
                              LocalTime checkInTime, LocalTime checkOutTime, List<String> imageUrls, Integer version) {}

    public record RoomTypeRequest(String name, String description, Integer capacity, Integer basePrice,
                                  Integer roomCount, Boolean visible, Integer sortOrder) {}

    public record RoomTypeView(long roomTypeId, String name, String description, int capacity, int basePrice,
                               int roomCount, String status, int sortOrder) {
        public static RoomTypeView from(RoomType room) {
            return new RoomTypeView(room.getRoomTypeId(), room.getName(), room.getDescription(), room.getCapacity(),
                    room.getBasePrice(), room.getRoomCount(), room.getStatus(), room.getSortOrder());
        }
    }

    /** 관계자 화면 목록 한 줄 */
    public record PartnerStayRow(long stayId, String name, String stayType, String address, String status,
                                 String rejectReason, String imageUrl, int roomTypeCount, int reviewCount,
                                 BigDecimal ratingAvg, LocalDateTime updatedAt) {}

    /** 숙소 상세 (관계자 화면, 공개 화면 공통). 공개 화면에는 판매 중인 객실만 담는다 */
    public record StayDetail(long stayId, String name, String stayType, String description, String address,
                             String sidoCode, String sigunguCode, BigDecimal lat, BigDecimal lng, String phone,
                             LocalTime checkInTime, LocalTime checkOutTime, String status, String rejectReason,
                             BigDecimal ratingAvg, int reviewCount, int version, List<String> imageUrls,
                             List<RoomTypeView> rooms) {
        public static StayDetail of(Stay stay, List<String> images, List<RoomTypeView> rooms) {
            return new StayDetail(stay.getStayId(), stay.getName(), stay.getStayType(), stay.getDescription(),
                    stay.getAddress(), stay.getSidoCode(), stay.getSigunguCode(), stay.getLat(), stay.getLng(),
                    stay.getPhone(), stay.getCheckInTime(), stay.getCheckOutTime(), stay.getStatus(),
                    stay.getRejectReason(), stay.getRatingAvg(), stay.getReviewCount(), stay.getVersion(),
                    images, rooms);
        }
    }

    // ===== [B-02] 객실 재고 =====

    /** from~to(둘 다 포함) 날짜의 재고를 연다. totalQty·price가 없으면 객실 유형 기본값 */
    public record InventoryRequest(LocalDate from, LocalDate to, Integer totalQty, Integer price) {}

    /** applied: 반영된 날짜 수, skipped: 이미 예약된 객실이 새 수량보다 많아 그대로 둔 날짜 수 */
    public record InventoryResult(int days, int applied, int skipped) {}

    public record InventoryRow(LocalDate stayDate, int totalQty, int soldQty, int price) {}

    /** 관계자 화면: 내 숙소에 들어온 예약 */
    public record PartnerReservationRow(long stayReservationId, String roomTypeName, int qty, LocalDate checkInDate,
                                        LocalDate checkOutDate, int guestCount, String guestName, String guestPhone,
                                        int totalAmount, String status, LocalDateTime createdAt) {}

    // ===== [B-01] 관리자 심사 =====

    public record AdminStayRow(long stayId, String name, String stayType, String address, String ownerNickname,
                               String status, String rejectReason, int roomTypeCount, LocalDateTime createdAt,
                               LocalDateTime updatedAt) {}

    public record Rejection(String reason) {}

    // ===== [B-03] 근처 숙소·빈방 (공개) =====

    /** 숙소 등록 화면의 지역 고르기 */
    public record RegionOption(String regionCode, String name) {}

    /** 행사 장소 좌표·지역 */
    public record EventPlace(long eventId, BigDecimal lat, BigDecimal lng, String sidoCode, String sigunguCode) {}

    /** distanceKm는 좌표로 찾았을 때만 */
    public record NearbyStay(long stayId, String name, String stayType, String address, String imageUrl,
                             BigDecimal ratingAvg, int reviewCount, Integer minPrice, Double distanceKm) {}

    /** basis: DISTANCE(행사장 반경) / REGION(같은 시·군·구 또는 시·도) / NONE(장소 정보 없음) */
    public record NearbyResponse(long eventId, String basis, double radiusKm, List<NearbyStay> stays) {}

    /** 객실 유형별 빈방. openNights: 재고가 열린 박 수, available: 모든 박에 남은 최소 객실 수 */
    public record RoomAvailabilityRow(long roomTypeId, int openNights, Integer available, Long totalPrice) {}

    /** totalPrice: 객실 1개 기준 전체 박 합계. bookable: 모든 박이 열려 있고 1개 이상 남음 */
    public record RoomAvailability(long roomTypeId, String name, String description, int capacity, int basePrice,
                                   int available, long totalPrice, boolean bookable) {}

    public record AvailabilityResponse(long stayId, LocalDate checkIn, LocalDate checkOut, int nights,
                                       List<RoomAvailability> rooms) {}

    public record ReviewView(long stayReviewId, String nickname, int rating, String content, LocalDateTime createdAt) {}

    // ===== [B-04][B-05][B-06] 예약·취소·리뷰 (로그인) =====

    /** 한 예약은 객실 유형 하나. eventId는 행사 상세에서 들어왔을 때만 */
    public record ReserveRequest(Long stayId, Long roomTypeId, Integer qty, LocalDate checkIn, LocalDate checkOut,
                                 Integer guestCount, String guestName, String guestPhone, Long eventId) {}

    /** 예약 직후·결제 후 상태. serverNow로 화면이 결제 남은 시간을 센다 (공통 규칙 1) */
    public record ReservationResult(long stayReservationId, String status, int totalAmount, LocalDateTime expiresAt,
                                    LocalDateTime serverNow) {}

    /** 내 예약 목록 조회 한 줄 (가공 전) */
    public record MyReservationRow(long stayReservationId, long stayId, String stayName, String imageUrl,
                                   String roomTypeName, int qty, LocalDate checkInDate, LocalDate checkOutDate,
                                   int guestCount, String guestName, int totalAmount, String status,
                                   LocalDateTime expiresAt, LocalDateTime createdAt, boolean reviewed, Long eventId) {}

    public record MyReservation(long stayReservationId, long stayId, String stayName, String imageUrl,
                                String roomTypeName, int qty, LocalDate checkInDate, LocalDate checkOutDate,
                                int nights, int guestCount, String guestName, int totalAmount, String status,
                                LocalDateTime expiresAt, LocalDateTime createdAt, boolean canPay, boolean canCancel,
                                boolean canReview, boolean reviewed, Long eventId) {}

    public record ReviewRequest(Integer rating, String content) {}

    /** 예약 상세 한 박 (재고 반환용) */
    public record ReservationNight(long roomTypeId, LocalDate stayDate, int qty) {}

    /** 예약 당시 1박 가격 */
    public record NightPrice(LocalDate stayDate, int price) {}

    /** 예약 가능 회원 확인용 */
    public record BookingMember(long memberId, String status, boolean emailVerified) {}
}
