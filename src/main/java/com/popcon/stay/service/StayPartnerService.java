package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.InventoryRequest;
import com.popcon.stay.dto.StayDtos.InventoryResult;
import com.popcon.stay.dto.StayDtos.InventoryRow;
import com.popcon.stay.dto.StayDtos.PartnerReservationRow;
import com.popcon.stay.dto.StayDtos.PartnerStayRow;
import com.popcon.stay.dto.StayDtos.RoomTypeRequest;
import com.popcon.stay.dto.StayDtos.RoomTypeView;
import com.popcon.stay.dto.StayDtos.StayDetail;
import com.popcon.stay.dto.StayDtos.StayRequest;
import com.popcon.stay.mapper.StayMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * [B-01] 숙소 등록(사진·객실 유형)·심사 요청, [B-02] 날짜별 객실 재고 (관계자 유형 STAY).
 * 소유자 검증은 여기서 한다: 숙소를 읽어 owner_member_id가 로그인 회원인지 확인하고, 수정 SQL도 owner로 좁힌다.
 * TODO(확인 필요): 승인된 숙소를 고치면 다시 심사받아야 하는지. 지금은 승인 상태를 그대로 둔다.
 */
@Service
public class StayPartnerService {

    static final String PARTNER_TYPE = "STAY";
    static final LocalTime DEFAULT_CHECK_IN = LocalTime.of(15, 0);
    static final LocalTime DEFAULT_CHECK_OUT = LocalTime.of(11, 0);
    static final int ROOM_CAPACITY_MAX = 20;
    static final int ROOM_COUNT_MAX = 999;
    static final int PRICE_MAX = 10_000_000;

    private final StayMapper mapper;

    public StayPartnerService(StayMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public List<PartnerStayRow> myStays(long memberId) {
        requireStayPartner(memberId);
        return mapper.findOwnerStays(memberId);
    }

    @Transactional(readOnly = true)
    public StayDetail detail(long memberId, long stayId) {
        Stay stay = requireOwnStay(memberId, stayId);
        return toDetail(stay);
    }

    @Transactional
    public StayDetail create(long memberId, StayRequest request) {
        requireStayPartner(memberId);
        Stay stay = new Stay();
        stay.setOwnerMemberId(memberId);
        apply(stay, request);
        List<String> images = images(request.imageUrls());
        mapper.insert(stay);
        if (!images.isEmpty()) mapper.insertImages(stay.getStayId(), images);
        return toDetail(mapper.findById(stay.getStayId()));
    }

    /** ③ 낙관적 락. 화면이 받은 version이 지금과 다르면 409 → 화면이 다시 불러온다 */
    @Transactional
    public StayDetail update(long memberId, long stayId, StayRequest request) {
        Stay stay = requireOwnStay(memberId, stayId);
        if (Stay.HIDDEN.equals(stay.getStatus())) {
            throw new StayException(HttpStatus.CONFLICT, "관리자가 숨긴 숙소는 고칠 수 없어요. 관리자에게 문의해 주세요.");
        }
        if (request.version() == null) throw StayRules.bad("수정할 숙소 정보를 다시 불러와 주세요.");
        apply(stay, request);
        stay.setVersion(request.version());
        List<String> images = images(request.imageUrls());
        if (mapper.update(stay) != 1) {
            throw new StayException(HttpStatus.CONFLICT, "다른 곳에서 먼저 수정했어요. 다시 불러온 뒤 고쳐 주세요.");
        }
        mapper.deleteImages(stayId);
        if (!images.isEmpty()) mapper.insertImages(stayId, images);
        return toDetail(mapper.findById(stayId));
    }

    /** DRAFT·REJECTED → PENDING. 판매 중인 객실 유형이 하나 이상 있어야 한다 */
    @Transactional
    public StayDetail submit(long memberId, long stayId) {
        requireOwnStay(memberId, stayId);
        if (mapper.countActiveRoomTypes(stayId) == 0) {
            throw new StayException(HttpStatus.CONFLICT, "객실 유형을 하나 이상 등록해야 심사를 요청할 수 있어요.");
        }
        if (mapper.submit(stayId, memberId) != 1) {
            throw new StayException(HttpStatus.CONFLICT, "이미 심사 중이거나 승인된 숙소예요.");
        }
        return toDetail(mapper.findById(stayId));
    }

    @Transactional
    public RoomTypeView createRoom(long memberId, long stayId, RoomTypeRequest request) {
        requireOwnStay(memberId, stayId);
        RoomType room = new RoomType();
        room.setStayId(stayId);
        apply(room, request);
        mapper.insertRoomType(room);
        return RoomTypeView.from(mapper.findRoomType(stayId, room.getRoomTypeId()));
    }

    @Transactional
    public RoomTypeView updateRoom(long memberId, long stayId, long roomTypeId, RoomTypeRequest request) {
        requireOwnStay(memberId, stayId);
        RoomType room = requireRoom(stayId, roomTypeId);
        apply(room, request);
        mapper.updateRoomType(room);
        return RoomTypeView.from(mapper.findRoomType(stayId, roomTypeId));
    }

    /**
     * [B-02] from~to(포함) 날짜의 재고를 연다·고친다. 없는 날짜는 새로 만들고, 있는 날짜는
     * 이미 예약된 객실 수가 새 수량 이하일 때만 바꾼다 (그 밖의 날짜는 skipped).
     */
    @Transactional
    public InventoryResult openInventory(long memberId, long stayId, long roomTypeId, InventoryRequest request) {
        requireOwnStay(memberId, stayId);
        RoomType room = requireRoom(stayId, roomTypeId);
        LocalDate today = LocalDate.now(Policy.ZONE);
        LocalDate from = request.from();
        LocalDate to = request.to() == null ? from : request.to();
        if (from == null) throw StayRules.bad("시작 날짜를 골라 주세요.");
        if (to.isBefore(from)) throw StayRules.bad("끝 날짜는 시작 날짜와 같거나 뒤여야 해요.");
        if (from.isBefore(today)) throw StayRules.bad("지난 날짜의 재고는 바꿀 수 없어요.");
        if (to.isAfter(today.plusDays(Policy.STAY_BOOKABLE_DAYS))) {
            throw StayRules.bad("오늘부터 " + Policy.STAY_BOOKABLE_DAYS + "일 안의 날짜만 열 수 있어요.");
        }
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        if (days > Policy.STAY_INVENTORY_MAX_DAYS) {
            throw StayRules.bad("한 번에 " + Policy.STAY_INVENTORY_MAX_DAYS + "일까지 열 수 있어요.");
        }
        int qty = request.totalQty() == null ? room.getRoomCount()
                : StayRules.requiredInt(request.totalQty(), 0, ROOM_COUNT_MAX, "판매 객실 수");
        int price = request.price() == null ? room.getBasePrice()
                : StayRules.requiredInt(request.price(), 0, PRICE_MAX, "1박 가격");
        List<LocalDate> dates = new ArrayList<>(days);
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) dates.add(day);
        mapper.insertMissingInventory(roomTypeId, dates, qty, price);
        int applied = mapper.updateInventory(roomTypeId, from, to, qty, price);
        return new InventoryResult(days, applied, days - applied);
    }

    @Transactional(readOnly = true)
    public List<InventoryRow> inventory(long memberId, long stayId, long roomTypeId, LocalDate from, LocalDate to) {
        requireOwnStay(memberId, stayId);
        requireRoom(stayId, roomTypeId);
        LocalDate start = from == null ? LocalDate.now(Policy.ZONE) : from;
        LocalDate limit = start.plusDays(Policy.STAY_BOOKABLE_DAYS);
        LocalDate end = to == null || to.isBefore(start) ? start.plusDays(Policy.STAY_INVENTORY_MAX_DAYS - 1L)
                : to.isAfter(limit) ? limit : to;
        return mapper.findInventory(roomTypeId, start, end);
    }

    @Transactional(readOnly = true)
    public PageResponse<PartnerReservationRow> reservations(long memberId, long stayId, PageRequest page) {
        requireOwnStay(memberId, stayId);
        return new PageResponse<>(mapper.findStayReservations(stayId, page), mapper.countStayReservations(stayId), page);
    }

    private void apply(Stay stay, StayRequest request) {
        stay.setName(StayRules.requiredText(request.name(), 100, "숙소 이름"));
        String type = request.stayType() == null ? "" : request.stayType().trim();
        if (!StayRules.STAY_TYPES.contains(type)) throw StayRules.bad("숙소 유형을 골라 주세요.");
        stay.setStayType(type);
        stay.setDescription(StayRules.optionalText(request.description(), 5000, "숙소 소개"));
        stay.setAddress(StayRules.requiredText(request.address(), 200, "주소"));
        // 지역 코드는 근처 숙소 찾기(좌표가 없는 행사장)에 쓴다. region 테이블에 있는 코드만 받는다
        String sido = StayRules.optionalText(request.sidoCode(), 10, "시·도 코드");
        String sigungu = StayRules.optionalText(request.sigunguCode(), 10, "시·군·구 코드");
        if ((sido != null && mapper.countRegion(sido, 1) != 1) || (sigungu != null && mapper.countRegion(sigungu, 2) != 1)) {
            throw StayRules.bad("지역을 다시 골라 주세요.");
        }
        stay.setSidoCode(sido);
        stay.setSigunguCode(sigungu);
        BigDecimal lat = request.lat();
        BigDecimal lng = request.lng();
        if ((lat == null) != (lng == null)) throw StayRules.bad("위도와 경도는 함께 입력해 주세요.");
        if (lat != null && (lat.abs().compareTo(BigDecimal.valueOf(90)) > 0 || lng.abs().compareTo(BigDecimal.valueOf(180)) > 0)) {
            throw StayRules.bad("위도·경도 값을 다시 확인해 주세요.");
        }
        stay.setLat(lat);
        stay.setLng(lng);
        stay.setPhone(StayRules.phone(request.phone(), false));
        stay.setCheckInTime(Objects.requireNonNullElse(request.checkInTime(), DEFAULT_CHECK_IN));
        stay.setCheckOutTime(Objects.requireNonNullElse(request.checkOutTime(), DEFAULT_CHECK_OUT));
    }

    private static List<String> images(List<String> urls) {
        if (urls == null) return List.of();
        List<String> images = urls.stream().map(StayRules::imageUrl).filter(Objects::nonNull).distinct().toList();
        if (images.size() > Policy.STAY_IMAGE_MAX) throw StayRules.bad("사진은 " + Policy.STAY_IMAGE_MAX + "장까지 올릴 수 있어요.");
        return images;
    }

    private static void apply(RoomType room, RoomTypeRequest request) {
        room.setName(StayRules.requiredText(request.name(), 100, "객실 이름"));
        room.setDescription(StayRules.optionalText(request.description(), 1000, "객실 설명"));
        room.setCapacity(StayRules.requiredInt(request.capacity(), 1, ROOM_CAPACITY_MAX, "최대 인원"));
        room.setBasePrice(StayRules.requiredInt(request.basePrice(), 0, PRICE_MAX, "1박 기본 가격"));
        room.setRoomCount(StayRules.requiredInt(request.roomCount(), 0, ROOM_COUNT_MAX, "객실 수"));
        room.setStatus(Boolean.FALSE.equals(request.visible()) ? RoomType.HIDDEN : RoomType.ACTIVE);
        room.setSortOrder(request.sortOrder() == null ? 0 : StayRules.requiredInt(request.sortOrder(), 0, 999, "표시 순서"));
    }

    private StayDetail toDetail(Stay stay) {
        long stayId = stay.getStayId();
        return StayDetail.of(stay, mapper.findImages(stayId),
                mapper.findRoomTypes(stayId, false).stream().map(RoomTypeView::from).toList());
    }

    private RoomType requireRoom(long stayId, long roomTypeId) {
        RoomType room = mapper.findRoomType(stayId, roomTypeId);
        if (room == null) throw new StayException(HttpStatus.NOT_FOUND, "객실 유형을 찾을 수 없어요.");
        return room;
    }

    /** 소유자 검증 (AGENTS.md 7장). 남의 숙소는 없는 것처럼 404 */
    private Stay requireOwnStay(long memberId, long stayId) {
        requireStayPartner(memberId);
        Stay stay = mapper.findById(stayId);
        if (stay == null || stay.getOwnerMemberId() == null || stay.getOwnerMemberId() != memberId) {
            throw new StayException(HttpStatus.NOT_FOUND, "숙소를 찾을 수 없어요.");
        }
        return stay;
    }

    private void requireStayPartner(long memberId) {
        if (mapper.countActivePartner(memberId, PARTNER_TYPE) != 1) {
            throw new StayException(HttpStatus.FORBIDDEN, "'숙소' 유형을 승인받은 관계자만 쓸 수 있어요.");
        }
    }
}
