package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.dto.StayDtos.EventPlace;
import com.popcon.stay.dto.StayDtos.RoomAvailabilityRow;
import com.popcon.stay.mapper.StayMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [B-03] 근처 숙소·빈방 */
class StayQueryServiceTest {

    private static RoomType room() {
        RoomType room = new RoomType();
        room.setRoomTypeId(30L);
        room.setName("스탠다드");
        room.setCapacity(2);
        room.setBasePrice(80000);
        return room;
    }

    @Test
    void 모든_박에_재고가_열려_있고_남아야_예약할_수_있다() {
        assertThat(StayQueryService.toAvailability(room(), new RoomAvailabilityRow(30L, 3, 2, 240000L), 3).bookable()).isTrue();
        // 3박 중 2박만 열림
        var partial = StayQueryService.toAvailability(room(), new RoomAvailabilityRow(30L, 2, 2, 160000L), 3);
        assertThat(partial.bookable()).isFalse();
        assertThat(partial.available()).isZero();
        // 매진
        assertThat(StayQueryService.toAvailability(room(), new RoomAvailabilityRow(30L, 3, 0, 240000L), 3).bookable()).isFalse();
        // 재고 없음
        assertThat(StayQueryService.toAvailability(room(), null, 3).bookable()).isFalse();
    }

    @Test
    void 행사장_좌표가_있으면_반경_사각형으로_찾는다() {
        StayMapper mapper = mock(StayMapper.class);
        when(mapper.findEventPlace(1L)).thenReturn(new EventPlace(1L, new BigDecimal("37.5"), new BigDecimal("127.0"), "11", "11710"));
        when(mapper.findNearbyByDistance(any(), any(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyDouble(), anyInt(),
                any(), any()))
                .thenReturn(List.of());

        var response = new StayQueryService(mapper).nearby(1L);

        assertThat(response.basis()).isEqualTo("DISTANCE");
        var minLat = org.mockito.ArgumentCaptor.forClass(Double.class);
        var maxLat = org.mockito.ArgumentCaptor.forClass(Double.class);
        // 카드의 최저가는 오늘부터 예약 가능 기간 안의 남은 객실 가격으로 센다
        LocalDate today = LocalDate.now(Policy.ZONE);
        verify(mapper).findNearbyByDistance(any(), any(), minLat.capture(), maxLat.capture(), anyDouble(), anyDouble(),
                anyDouble(), anyInt(), eq(today), eq(today.plusDays(Policy.STAY_BOOKABLE_DAYS)));
        assertThat(maxLat.getValue() - minLat.getValue()).isCloseTo(2 * 5.0 / 111.0, within(1e-9));
        verify(mapper, never()).findNearbyByRegion(anyString(), anyString(), anyInt(), any(), any());
    }

    @Test
    void 좌표가_없으면_같은_시군구로_찾는다() {
        StayMapper mapper = mock(StayMapper.class);
        when(mapper.findEventPlace(1L)).thenReturn(new EventPlace(1L, null, null, "11", "11710"));

        var response = new StayQueryService(mapper).nearby(1L);

        assertThat(response.basis()).isEqualTo("REGION");
        verify(mapper).findNearbyByRegion(eq("11"), eq("11710"), anyInt(), any(), any());
    }
}
