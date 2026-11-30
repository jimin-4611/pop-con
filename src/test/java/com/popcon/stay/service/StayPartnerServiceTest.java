package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.InventoryRequest;
import com.popcon.stay.dto.StayDtos.StayRequest;
import com.popcon.stay.mapper.StayMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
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
    private StayPartnerService service;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        mapper = mock(StayMapper.class);
        service = new StayPartnerService(mapper);
        today = LocalDate.now(Policy.ZONE);
        when(mapper.countActivePartner(OWNER, "STAY")).thenReturn(1);
        Stay stay = new Stay();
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
        verify(mapper, never()).update(any());
    }

    @Test
    void 다른_곳에서_먼저_고쳤으면_409이고_사진도_바꾸지_않는다() {
        when(mapper.update(any())).thenReturn(0);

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
}
