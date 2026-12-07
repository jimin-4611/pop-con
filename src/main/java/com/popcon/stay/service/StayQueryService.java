package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.AvailabilityResponse;
import com.popcon.stay.dto.StayDtos.EventPlace;
import com.popcon.stay.dto.StayDtos.NearbyResponse;
import com.popcon.stay.dto.StayDtos.NearbyStay;
import com.popcon.stay.dto.StayDtos.RegionOption;
import com.popcon.stay.dto.StayDtos.ReviewView;
import com.popcon.stay.dto.StayDtos.RoomAvailability;
import com.popcon.stay.dto.StayDtos.RoomAvailabilityRow;
import com.popcon.stay.dto.StayDtos.RoomTypeView;
import com.popcon.stay.dto.StayDtos.StayDetail;
import com.popcon.stay.mapper.StayMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** [B-03] 행사 근처 숙소, 숙소 상세·빈방·리뷰 (비회원 공개). 승인(APPROVED)된 숙소만 보인다 */
@Service
public class StayQueryService {

    /** 위도 1도 ≒ 111km */
    static final double KM_PER_DEGREE = 111.0;

    private final StayMapper mapper;

    public StayQueryService(StayMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 행사장 좌표가 있으면 반경 {@link Policy#STAY_NEARBY_RADIUS_KM}km 안을 가까운 순으로,
     * 좌표가 없으면 같은 시·군·구(없으면 시·도) 숙소를 찾는다.
     */
    @Transactional(readOnly = true)
    public NearbyResponse nearby(long eventId) {
        EventPlace place = mapper.findEventPlace(eventId);
        if (place == null) throw new StayException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
        double radius = Policy.STAY_NEARBY_RADIUS_KM;
        // 카드의 "n원~"은 지금 예약할 수 있는 날(오늘부터 예약 가능 기간)의 가장 싼 1박 가격
        LocalDate today = LocalDate.now(Policy.ZONE);
        LocalDate lastDay = today.plusDays(Policy.STAY_BOOKABLE_DAYS);
        if (place.lat() != null && place.lng() != null) {
            double lat = place.lat().doubleValue();
            double lng = place.lng().doubleValue();
            double dLat = radius / KM_PER_DEGREE;
            double dLng = radius / (KM_PER_DEGREE * Math.max(Math.cos(Math.toRadians(lat)), 0.01));
            List<NearbyStay> stays = mapper.findNearbyByDistance(place.lat(), place.lng(), lat - dLat, lat + dLat,
                    lng - dLng, lng + dLng, radius, Policy.STAY_NEARBY_LIMIT, today, lastDay);
            return new NearbyResponse(eventId, "DISTANCE", radius, stays);
        }
        if (place.sigunguCode() != null || place.sidoCode() != null) {
            return new NearbyResponse(eventId, "REGION", radius,
                    mapper.findNearbyByRegion(place.sidoCode(), place.sigunguCode(), Policy.STAY_NEARBY_LIMIT,
                            today, lastDay));
        }
        return new NearbyResponse(eventId, "NONE", radius, List.of());
    }

    /** 숙소 등록 화면의 지역 목록 (행사가 없는 지역도 모두) */
    @Transactional(readOnly = true)
    public List<RegionOption> regions(String parentCode) {
        String parent = parentCode == null || parentCode.isBlank() ? null : parentCode.trim();
        if (parent != null && parent.length() > 10) throw StayRules.bad("지역 코드를 다시 확인해 주세요.");
        return mapper.findRegions(parent);
    }

    @Transactional(readOnly = true)
    public StayDetail detail(long stayId) {
        Stay stay = requireApproved(stayId);
        return StayDetail.of(stay, mapper.findImages(stayId),
                mapper.findRoomTypes(stayId, true).stream().map(RoomTypeView::from).toList());
    }

    /** 객실 유형별로 [checkIn, checkOut) 모든 박에 재고가 열려 있고 1개 이상 남았는지 */
    @Transactional(readOnly = true)
    public AvailabilityResponse availability(long stayId, LocalDate checkIn, LocalDate checkOut) {
        requireApproved(stayId);
        int nights = StayRules.nights(checkIn, checkOut, LocalDate.now(Policy.ZONE));
        Map<Long, RoomAvailabilityRow> rows = mapper.findAvailability(stayId, checkIn, checkOut).stream()
                .collect(Collectors.toMap(RoomAvailabilityRow::roomTypeId, Function.identity()));
        List<RoomAvailability> rooms = mapper.findRoomTypes(stayId, true).stream()
                .map(room -> toAvailability(room, rows.get(room.getRoomTypeId()), nights))
                .toList();
        return new AvailabilityResponse(stayId, checkIn, checkOut, nights, rooms);
    }

    @Transactional(readOnly = true)
    public PageResponse<ReviewView> reviews(long stayId, PageRequest page) {
        requireApproved(stayId);
        return new PageResponse<>(mapper.findReviews(stayId, page), mapper.countReviews(stayId), page);
    }

    static RoomAvailability toAvailability(RoomType room, RoomAvailabilityRow row, int nights) {
        boolean allOpen = row != null && row.openNights() == nights;
        int available = allOpen && row.available() != null ? Math.max(row.available(), 0) : 0;
        long total = allOpen && row.totalPrice() != null ? row.totalPrice() : 0L;
        return new RoomAvailability(room.getRoomTypeId(), room.getName(), room.getDescription(), room.getCapacity(),
                room.getBasePrice(), available, total, available > 0);
    }

    private Stay requireApproved(long stayId) {
        Stay stay = mapper.findById(stayId);
        if (stay == null || !Stay.APPROVED.equals(stay.getStatus())) {
            throw new StayException(HttpStatus.NOT_FOUND, "숙소를 찾을 수 없어요.");
        }
        return stay;
    }
}
