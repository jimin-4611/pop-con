package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.InventoryRequest;
import com.popcon.stay.dto.StayDtos.RoomTypeRequest;
import com.popcon.stay.dto.StayDtos.StayRequest;
import com.popcon.stay.mapper.StayMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [B-01][B-02] 숙소 등록·재고 규칙 */
class StayPartnerServiceTest {

    private static final long OWNER = 22L;
    private static final long STAY = 3L;
    private static final long ROOM = 30L;

    private StayMapper mapper;
    private Stay stay;
    private StayPartnerService service;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        mapper = mock(StayMapper.class);
        service = new StayPartnerService(mapper);
        today = LocalDate.now(Policy.ZONE);
        when(mapper.countActivePartner(OWNER, "STAY")).thenReturn(1);
        stay = new Stay();
        stay.setStayId(STAY);
        stay.setOwnerMemberId(OWNER);
        stay.setStatus(Stay.DRAFT);
        stay.setVersion(4);
        when(mapper.findById(STAY)).thenReturn(stay);
        RoomType room = new RoomType();
        room.setRoomTypeId(ROOM);
        room.setStayId(STAY);
        room.setRoomCount(5);
        room.setBasePrice(80000);
        when(mapper.findRoomType(STAY, ROOM)).thenReturn(room);
    }

    private static StayRequest request(Integer version) {
        return new StayRequest("팝콘 스테이", "HOTEL", null, "서울 송파구 올림픽로 1", null, null,
                new BigDecimal("37.5153000"), new BigDecimal("127.1028000"), "02-123-4567", null, null,
                List.of("https://img.example.com/a.jpg"), version);
    }

    @Test
    void STAY_유형이_없으면_숙소를_등록할_수_없다() {
        when(mapper.countActivePartner(OWNER, "STAY")).thenReturn(0);

        assertThatThrownBy(() -> service.create(OWNER, request(null)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper, never()).insert(any());
    }

    @Test
    void 남의_숙소는_없는_것처럼_보인다() {
        when(mapper.countActivePartner(99L, "STAY")).thenReturn(1);

        assertThatThrownBy(() -> service.update(99L, STAY, request(4)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(mapper, never()).update(any(), anyBoolean());
    }

    @Test
    void 다른_곳에서_먼저_고쳤으면_409이고_사진도_바꾸지_않는다() {
        when(mapper.update(any(), anyBoolean())).thenReturn(0);

        assertThatThrownBy(() -> service.update(OWNER, STAY, request(3)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).deleteImages(anyLong());
    }

    @Test
    void 사진은_http_https_주소만_받는다() {
        StayRequest bad = new StayRequest("팝콘 스테이", "HOTEL", null, "서울", null, null, null, null, null, null, null,
                List.of("javascript:alert(1)"), null);

        assertThatThrownBy(() -> service.create(OWNER, bad)).isInstanceOf(StayException.class);
        verify(mapper, never()).insert(any());
    }

    @Test
    void 직접_올린_사진_경로도_받는다() {
        String uploaded = "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png";
        StayRequest withUpload = new StayRequest("팝콘 스테이", "HOTEL", null, "서울", null, null, null, null, null, null, null,
                List.of(uploaded, "https://img.example.com/a.jpg"), null);
        doAnswer(invocation -> {
            invocation.<Stay>getArgument(0).setStayId(STAY);
            return 1;
        }).when(mapper).insert(any());

        service.create(OWNER, withUpload);

        verify(mapper).insertImages(STAY, List.of(uploaded, "https://img.example.com/a.jpg"));
    }

    @Test
    void 객실_유형이_없으면_심사를_요청할_수_없다() {
        when(mapper.countActiveRoomTypes(STAY)).thenReturn(0);

        assertThatThrownBy(() -> service.submit(OWNER, STAY)).isInstanceOf(StayException.class);
        verify(mapper, never()).submit(anyLong(), anyLong());
    }

    @Test
    void 재고를_열면_없는_날짜를_만들고_예약보다_적게_줄인_날짜는_건너뛴다() {
        LocalDate from = today.plusDays(1);
        LocalDate to = from.plusDays(4);
        when(mapper.updateInventory(ROOM, from, to, 3, 90000)).thenReturn(4);

        var result = service.openInventory(OWNER, STAY, ROOM, new InventoryRequest(from, to, 3, 90000));

        assertThat(result.days()).isEqualTo(5);
        assertThat(result.applied()).isEqualTo(4);
        assertThat(result.skipped()).isEqualTo(1);
        verify(mapper).insertMissingInventory(eq(ROOM), eq(List.of(from, from.plusDays(1), from.plusDays(2),
                from.plusDays(3), from.plusDays(4))), eq(3), eq(90000));
    }

    @Test
    void 수량과_가격을_비우면_객실_유형_기본값으로_연다() {
        LocalDate day = today.plusDays(2);
        when(mapper.updateInventory(ROOM, day, day, 5, 80000)).thenReturn(1);

        var result = service.openInventory(OWNER, STAY, ROOM, new InventoryRequest(day, null, null, null));

        assertThat(result.applied()).isEqualTo(1);
    }

    @Test
    void 지난_날짜와_너무_긴_기간은_열_수_없다() {
        assertThatThrownBy(() -> service.openInventory(OWNER, STAY, ROOM,
                new InventoryRequest(today.minusDays(1), today, 1, 1000))).isInstanceOf(StayException.class);
        assertThatThrownBy(() -> service.openInventory(OWNER, STAY, ROOM,
                new InventoryRequest(today, today.plusDays(Policy.STAY_INVENTORY_MAX_DAYS), 1, 1000)))
                .isInstanceOf(StayException.class);
        verify(mapper, never()).insertMissingInventory(anyLong(), anyList(), anyInt(), anyInt());
    }

    @Test
    void 판매_객실_수는_객실_수보다_많이_열_수_없다() {
        LocalDate day = today.plusDays(3);

        assertThatThrownBy(() -> service.openInventory(OWNER, STAY, ROOM, new InventoryRequest(day, day, 99, 50000)))
                .isInstanceOfSatisfying(StayException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("5실");
                });
        verify(mapper, never()).insertMissingInventory(anyLong(), anyList(), anyInt(), anyInt());
        verify(mapper, never()).updateInventory(anyLong(), any(), any(), anyInt(), anyInt());
    }

    @Test
    void 객실_수를_줄이면_앞으로의_재고도_그_수로_낮춘다() {
        when(mapper.updateRoomType(any(RoomType.class), eq(today))).thenReturn(1);

        service.updateRoom(OWNER, STAY, ROOM, new RoomTypeRequest("디럭스", null, 2, 80000, 2, true, 0));

        verify(mapper).capInventory(ROOM, today, 2);
        verify(mapper).updateRoomType(any(RoomType.class), eq(today));
    }

    @Test
    void 앞으로_더_많이_예약된_날이_있으면_객실_수를_줄일_수_없다() {
        when(mapper.updateRoomType(any(RoomType.class), eq(today))).thenReturn(0);

        assertThatThrownBy(() -> service.updateRoom(OWNER, STAY, ROOM,
                new RoomTypeRequest("디럭스", null, 2, 80000, 0, true, 0)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void 시군구가_고른_시도에_속하지_않으면_저장하지_않는다() {
        when(mapper.countRegion("11", 1)).thenReturn(1);
        when(mapper.countRegion("26110", 2)).thenReturn(1);
        when(mapper.countSigunguInSido("26110", "11")).thenReturn(0);
        StayRequest base = request(null);
        StayRequest mismatched = new StayRequest(base.name(), base.stayType(), null, base.address(), "11", "26110",
                base.lat(), base.lng(), base.phone(), null, null, base.imageUrls(), null);

        assertThatThrownBy(() -> service.create(OWNER, mismatched))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(mapper, never()).insert(any());
    }

    @Test
    void 시도_없이_시군구만_보내면_저장하지_않는다() {
        when(mapper.countRegion("26110", 2)).thenReturn(1);
        StayRequest base = request(null);
        StayRequest noSido = new StayRequest(base.name(), base.stayType(), null, base.address(), null, "26110",
                base.lat(), base.lng(), base.phone(), null, null, base.imageUrls(), null);

        assertThatThrownBy(() -> service.create(OWNER, noSido)).isInstanceOf(StayException.class);
        verify(mapper, never()).insert(any());
    }

    /** request(4)와 같은 내용으로 승인된 숙소. 연락처는 DB처럼 숫자만, 좌표는 자릿수만 다른 같은 값 */
    private void approvedLikeRequest() {
        stay.setStatus(Stay.APPROVED);
        stay.setName("팝콘 스테이");
        stay.setStayType("HOTEL");
        stay.setAddress("서울 송파구 올림픽로 1");
        stay.setLat(new BigDecimal("37.5153"));
        stay.setLng(new BigDecimal("127.1028"));
        stay.setPhone("021234567");
        stay.setCheckInTime(LocalTime.of(15, 0));
        stay.setCheckOutTime(LocalTime.of(11, 0));
        when(mapper.findImages(STAY)).thenReturn(List.of("https://img.example.com/a.jpg"));
        when(mapper.update(any(), anyBoolean())).thenReturn(1);
    }

    @Test
    void 승인된_숙소의_이름을_바꾸면_다시_심사를_받는다() {
        approvedLikeRequest();
        StayRequest base = request(4);
        StayRequest renamed = new StayRequest("팝콘 스테이 2호점", base.stayType(), null, base.address(), null, null,
                base.lat(), base.lng(), base.phone(), null, null, base.imageUrls(), 4);

        service.update(OWNER, STAY, renamed);

        verify(mapper).update(any(Stay.class), eq(true));
    }

    @Test
    void 승인된_숙소의_좌표_소개_연락처를_바꾸면_다시_심사를_받는다() {
        StayRequest base = request(4);
        List<StayRequest> changes = List.of(
                new StayRequest(base.name(), base.stayType(), null, base.address(), null, null,
                        new BigDecimal("37.6000000"), base.lng(), base.phone(), null, null, base.imageUrls(), 4),
                new StayRequest(base.name(), base.stayType(), "새 소개", base.address(), null, null,
                        base.lat(), base.lng(), base.phone(), null, null, base.imageUrls(), 4),
                new StayRequest(base.name(), base.stayType(), null, base.address(), null, null,
                        base.lat(), base.lng(), "010-1111-2222", null, null, base.imageUrls(), 4));
        for (StayRequest change : changes) {
            setUp();
            approvedLikeRequest();

            service.update(OWNER, STAY, change);

            verify(mapper).update(any(Stay.class), eq(true));
        }
    }

    @Test
    void 사진_순서만_바꿔도_다시_심사를_받고_사진을_새로_저장한다() {
        approvedLikeRequest();
        when(mapper.findImages(STAY)).thenReturn(List.of("https://img.example.com/a.jpg", "https://img.example.com/b.jpg"));
        StayRequest base = request(4);
        StayRequest reordered = new StayRequest(base.name(), base.stayType(), null, base.address(), null, null,
                base.lat(), base.lng(), base.phone(), null, null,
                List.of("https://img.example.com/b.jpg", "https://img.example.com/a.jpg"), 4);

        service.update(OWNER, STAY, reordered);

        verify(mapper).update(any(Stay.class), eq(true));
        verify(mapper).deleteImages(STAY);
        verify(mapper).insertImages(STAY, List.of("https://img.example.com/b.jpg", "https://img.example.com/a.jpg"));
    }

    @Test
    void 승인된_숙소를_그대로_저장하면_승인_상태를_유지하고_사진도_건드리지_않는다() {
        approvedLikeRequest();

        service.update(OWNER, STAY, request(4));

        verify(mapper).update(any(Stay.class), eq(false));
        verify(mapper, never()).deleteImages(anyLong());
        verify(mapper, never()).insertImages(anyLong(), anyList());
    }

    @Test
    void 체크인_체크아웃_시각만_바꾸면_다시_심사하지_않는다() {
        approvedLikeRequest();
        StayRequest base = request(4);
        StayRequest retimed = new StayRequest(base.name(), base.stayType(), null, base.address(), null, null,
                base.lat(), base.lng(), base.phone(), LocalTime.of(16, 0), LocalTime.of(10, 0), base.imageUrls(), 4);

        service.update(OWNER, STAY, retimed);

        verify(mapper).update(any(Stay.class), eq(false));
    }

    @Test
    void 옛_version으로_승인된_숙소를_고치면_409이고_상태도_사진도_바뀌지_않는다() {
        approvedLikeRequest();
        when(mapper.update(any(), anyBoolean())).thenReturn(0);
        StayRequest base = request(3);
        StayRequest renamed = new StayRequest("다른 이름", base.stayType(), null, base.address(), null, null,
                base.lat(), base.lng(), base.phone(), null, null, List.of("https://img.example.com/c.jpg"), 3);

        assertThatThrownBy(() -> service.update(OWNER, STAY, renamed))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).deleteImages(anyLong());
        verify(mapper, never()).insertImages(anyLong(), anyList());
    }
}
