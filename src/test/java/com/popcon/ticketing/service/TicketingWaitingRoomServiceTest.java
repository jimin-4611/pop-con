package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.TicketingWaitingStatus;
import com.popcon.ticketing.dto.TicketingWaitingStatus.State;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper.Room;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository.Snapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-18] 대기실: 입장 몫 안이면 참가 응답이 바로 입장, 앞쪽 순번은 짧은 간격으로 다시 묻는다 */
class TicketingWaitingRoomServiceTest {
    private static final long TICKETING = 11L;
    private static final long MEMBER = 5L;

    private TicketingWaitingRoomMapper mapper;
    private TicketingWaitingRoomRepository repository;
    private TicketingWaitingRoomService service;
    private AdmissionRateService admissionRate;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        mapper = mock(TicketingWaitingRoomMapper.class);
        repository = mock(TicketingWaitingRoomRepository.class);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.empty());
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findRoom(TICKETING)).thenReturn(new Room(TICKETING, now.minusHours(1), now.plusHours(1), 99L));
        admissionRate = mock(AdmissionRateService.class);
        when(admissionRate.batchPerRoom()).thenReturn(8);
        service = new TicketingWaitingRoomService(mapper, repository, hooks, admissionRate);
    }

    private void joinReturns(Snapshot snapshot) {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(true), anyLong(), anyLong(), anyLong()))
                .thenReturn(snapshot);
    }

    @Test
    void joinWithFreeInitialCapacityIsAdmittedInTheSameResponse() {
        joinReturns(new Snapshot(State.WAITING, 0, 3, 0));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(false), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.ADMITTED, 0, 0, 0));

        TicketingWaitingStatus status = service.join(TICKETING, MEMBER);

        assertThat(status.state()).isEqualTo(State.ADMITTED);
        verify(repository).admit(eq(TICKETING), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void joinBehindTheCurrentBatchWaitsAndDoesNotRunAdmission() {
        long nextAt = System.currentTimeMillis() + 6_000;
        joinReturns(new Snapshot(State.WAITING, 30, 50, nextAt));

        TicketingWaitingStatus status = service.join(TICKETING, MEMBER);

        assertThat(status.state()).isEqualTo(State.WAITING);
        assertThat(status.pollAfterSeconds()).isBetween(1, 20);
        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void frontOfTheQueuePollsAfterOneSecondWhenAdmissionIsDue() {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 0, 50, 0));

        assertThat(service.status(TICKETING, MEMBER).pollAfterSeconds()).isEqualTo(1);
    }

    @Test
    void schedulerSkipsTheDatabaseWhenNoActiveRoomHasAnyoneWaiting() {
        when(repository.activeRoomIds(anyLong())).thenReturn(java.util.Set.of("11", "12"));
        when(repository.waitingCount(anyLong())).thenReturn(0L);

        service.admitQueuedMembers();

        verify(mapper, never()).findOpenRooms(org.mockito.ArgumentMatchers.any());
        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void schedulerAdmitsOnlyRoomsWithPeopleWaiting() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(repository.activeRoomIds(anyLong())).thenReturn(java.util.Set.of("11", "12"));
        when(repository.waitingCount(11L)).thenReturn(3L);
        when(repository.waitingCount(12L)).thenReturn(0L);
        when(mapper.findOpenRooms(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(
                new Room(11L, now.minusHours(1), now.plusHours(1), 99L), new Room(12L, now.minusHours(1), now.plusHours(1), 99L)));

        service.admitQueuedMembers();

        verify(repository).admit(eq(11L), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
        verify(repository, never()).admit(eq(12L), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void admissionUsesTheBatchSizeFromTheLoadBasedRate() {
        when(admissionRate.batchPerRoom()).thenReturn(30);
        joinReturns(new Snapshot(State.WAITING, 0, 50, 0));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(false), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.ADMITTED, 0, 0, 0));

        service.join(TICKETING, MEMBER);

        verify(repository).admit(eq(TICKETING), anyLong(), eq(Policy.WAITING_ROOM_INITIAL_ADMISSION), eq(30),
                eq(Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS), anyLong(), anyLong(), anyLong());
    }

    @Test
    void estimatedWaitFollowsTheCurrentAdmissionRate() {
        when(admissionRate.batchPerRoom()).thenReturn(30);
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 300, 50, System.currentTimeMillis()));

        // 300번째, 배치당 30명, 1초 간격 → 약 10초 (+ 스케줄러 지연 1초)
        assertThat(service.status(TICKETING, MEMBER).estimatedWaitSeconds()).isBetween(10L, 12L);
    }

    @Test
    void backOfTheQueueKeepsTheSlowPollInterval() {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 5_000, 50, 0));

        assertThat(service.status(TICKETING, MEMBER).pollAfterSeconds()).isEqualTo(20);
    }
}
