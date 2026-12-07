package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.ServerLoad;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper.Room;
import com.popcon.ticketing.repository.AdmissionRateRepository;
import com.popcon.ticketing.repository.AdmissionRateRepository.RateState;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-18] 입장 대상 회차는 판매 중이고 줄 선 사람이 있는 회차뿐이고, 조절은 주기마다 한 번만 한다 */
class AdmissionRateServiceTest {
    private AdmissionRateRepository rates;
    private TicketingWaitingRoomRepository waitingRoom;
    private TicketingWaitingRoomMapper mapper;
    private ServerLoadMonitor monitor;
    private AdmissionRateService service;

    @BeforeEach
    void setUp() {
        rates = mock(AdmissionRateRepository.class);
        waitingRoom = mock(TicketingWaitingRoomRepository.class);
        mapper = mock(TicketingWaitingRoomMapper.class);
        monitor = mock(ServerLoadMonitor.class);
        when(monitor.instanceId()).thenReturn("spring-a");
        when(rates.tryLead(any(), any())).thenReturn(true);
        when(rates.recentLoads(anyLong(), any())).thenReturn(List.of(
                new ServerLoad("spring-a", 200, 100, 0, 3, 10, 0, 0.2, 0)));
        service = new AdmissionRateService(monitor, rates, waitingRoom, mapper, 0);
    }

    private static Room room(long id) {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        return new Room(id, now.minusHours(1), now.plusHours(1), 99L);
    }

    @Test
    void noQueuedRoomMeansNoDatabaseRead() {
        when(waitingRoom.activeRoomIds(anyLong())).thenReturn(Set.of("11", "12"));
        when(waitingRoom.waitingCount(anyLong())).thenReturn(0L);

        assertThat(service.admittableRooms(System.currentTimeMillis())).isEmpty();
        verify(mapper, never()).findOpenRooms(any());
    }

    @Test
    void onlyOpenRoomsWithPeopleWaitingAreAdmittable() {
        when(waitingRoom.activeRoomIds(anyLong())).thenReturn(Set.of("11", "12", "13"));
        when(waitingRoom.waitingCount(11L)).thenReturn(3L);
        when(waitingRoom.waitingCount(12L)).thenReturn(0L);
        when(waitingRoom.waitingCount(13L)).thenReturn(40L);
        // 13은 오픈 전 대기실이라 판매 중 목록에 없다
        when(mapper.findOpenRooms(any())).thenReturn(List.of(room(11), room(12)));

        assertThat(service.admittableRooms(System.currentTimeMillis())).extracting(Room::ticketingId).containsExactly(11L);
    }

    @Test
    void aQueueBeforeOpeningDoesNotRaiseTheRate() {
        when(waitingRoom.activeRoomIds(anyLong())).thenReturn(Set.of("13"));
        when(waitingRoom.waitingCount(13L)).thenReturn(500L);
        when(mapper.findOpenRooms(any())).thenReturn(List.of());

        RateState next = service.adjust(System.currentTimeMillis());

        assertThat(next.rooms()).isZero();
        assertThat(next.rate()).isEqualTo(Policy.ADMISSION_RATE_START);
    }

    @Test
    void controlWaitsForTheFullIntervalSinceTheLastAdjustment() {
        long now = System.currentTimeMillis();
        long early = now - (Policy.ADMISSION_CONTROL_INTERVAL_MILLIS - 200);
        when(rates.rate()).thenReturn(new RateState(8, "HEALTHY", "", 1, early, early, 0));

        assertThat(service.control(now)).isFalse();
        verify(rates, never()).tryLead(any(), any());

        long onTime = now - Policy.ADMISSION_CONTROL_INTERVAL_MILLIS;
        when(rates.rate()).thenReturn(new RateState(8, "HEALTHY", "", 1, onTime, onTime, 0));
        assertThat(service.control(now)).isTrue();
    }
}
