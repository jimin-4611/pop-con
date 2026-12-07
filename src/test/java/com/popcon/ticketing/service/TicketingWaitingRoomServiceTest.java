package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Pace;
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
        when(admissionRate.pace()).thenReturn(new Pace(8, Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS));
        service = new TicketingWaitingRoomService(mapper, repository, hooks, admissionRate);
    }

    private void joinReturns(Snapshot snapshot) {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(true), anyLong(), anyLong(), anyLong()))
                .thenReturn(snapshot);
    }

    @Test
    void joinWithFreeInitialCapacityIsAdmittedInTheSameResponse() {
        joinReturns(new Snapshot(State.WAITING, 0, 3, 0, 0));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(false), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.ADMITTED, 0, 0, 0, 0));

        TicketingWaitingStatus status = service.join(TICKETING, MEMBER);

        assertThat(status.state()).isEqualTo(State.ADMITTED);
        verify(repository).admit(eq(TICKETING), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void joinDuringRedisRecoveryDoesNotUseFreeInitialCapacity() {
        long recoveryUntil = System.currentTimeMillis() + 60_000;
        joinReturns(new Snapshot(State.WAITING, 0, 3, 0, recoveryUntil));

        TicketingWaitingStatus status = service.join(TICKETING, MEMBER);

        assertThat(status.state()).isEqualTo(State.WAITING);
        assertThat(status.pollAfterSeconds()).isEqualTo(5);
        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void joinBehindTheCurrentBatchWaitsAndDoesNotRunAdmission() {
        long nextAt = System.currentTimeMillis() + 6_000;
        joinReturns(new Snapshot(State.WAITING, 30, 50, nextAt, 0));

        TicketingWaitingStatus status = service.join(TICKETING, MEMBER);

        assertThat(status.state()).isEqualTo(State.WAITING);
        assertThat(status.pollAfterSeconds()).isBetween(1, 20);
        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void frontOfTheQueuePollsAfterOneSecondWhenAdmissionIsDue() {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 0, 50, 0, 0));

        assertThat(service.status(TICKETING, MEMBER).pollAfterSeconds()).isEqualTo(1);
    }

    @Test
    void schedulerDoesNothingWhenNoRoomIsAdmittable() {
        when(admissionRate.admittableRooms(anyLong())).thenReturn(java.util.List.of());

        service.admitQueuedMembers();

        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void schedulerAdmitsEachAdmittableRoomAtTheCurrentPace() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(admissionRate.admittableRooms(anyLong())).thenReturn(java.util.List.of(
                new Room(11L, now.minusHours(1), now.plusHours(1), 99L)));
        when(admissionRate.pace()).thenReturn(new Pace(1, 3_000));

        service.admitQueuedMembers();

        verify(repository).admit(eq(11L), anyLong(), eq(Policy.WAITING_ROOM_INITIAL_ADMISSION), eq(1), eq(3_000L),
                anyLong(), anyLong(), anyLong());
        verify(repository, never()).admit(eq(12L), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void admissionUsesTheBatchSizeFromTheLoadBasedRate() {
        when(admissionRate.pace()).thenReturn(new Pace(30, Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS));
        joinReturns(new Snapshot(State.WAITING, 0, 50, 0, 0));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), eq(false), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.ADMITTED, 0, 0, 0, 0));

        service.join(TICKETING, MEMBER);

        verify(repository).admit(eq(TICKETING), anyLong(), eq(Policy.WAITING_ROOM_INITIAL_ADMISSION), eq(30),
                eq(Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS), anyLong(), anyLong(), anyLong());
    }

    @Test
    void estimatedWaitFollowsTheCurrentAdmissionRate() {
        when(admissionRate.pace()).thenReturn(new Pace(30, Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 300, 50, System.currentTimeMillis(), 0));

        // 300번째, 배치당 30명, 1초 간격 → 약 10초 (+ 스케줄러 지연 1초)
        assertThat(service.status(TICKETING, MEMBER).estimatedWaitSeconds()).isBetween(10L, 12L);
    }

    @Test
    void estimatedWaitUsesTheLongerIntervalWhenManyRoomsShareASlowRate() {
        when(admissionRate.pace()).thenReturn(new Pace(1, 3_000));
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 9, 50, System.currentTimeMillis(), 0));

        // 10번째(순번 9), 3초마다 1명 → 약 27초 (+ 스케줄러 지연 1초)
        assertThat(service.status(TICKETING, MEMBER).estimatedWaitSeconds()).isBetween(27L, 29L);
    }

    @Test
    void backOfTheQueueKeepsTheSlowPollInterval() {
        when(repository.status(eq(TICKETING), eq(MEMBER), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 5_000, 50, 0, 0));

        assertThat(service.status(TICKETING, MEMBER).pollAfterSeconds()).isEqualTo(20);
    }

    /** 오픈 순간 입장 요청이 몰려도 방 설정·추첨 여부는 잠깐 캐시해 요청마다 DB를 읽지 않는다 */
    @Test
    @SuppressWarnings("unchecked")
    void joinReadsTheRoomAndTheLotteryFlagOncePerCacheWindow() {
        TicketingSaleHook hook = mock(TicketingSaleHook.class);
        when(hook.allowsWaitingRoom(TICKETING)).thenReturn(true);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.of(hook));
        service = new TicketingWaitingRoomService(mapper, repository, hooks, admissionRate);
        joinReturns(new Snapshot(State.ADMITTED, 0, 0, 0, 0));

        for (long member = MEMBER; member < MEMBER + 20; member++) {
            when(repository.status(eq(TICKETING), eq(member), anyLong(), eq(true), anyLong(), anyLong(), anyLong()))
                    .thenReturn(new Snapshot(State.ADMITTED, 0, 0, 0, 0));
            assertThat(service.join(TICKETING, member).state()).isEqualTo(State.ADMITTED);
        }

        verify(mapper).findRoom(TICKETING);
        verify(hook).allowsWaitingRoom(TICKETING);
    }

    @Test
    void theOwnerIsStillRejectedFromTheCachedRoom() {
        joinReturns(new Snapshot(State.ADMITTED, 0, 0, 0, 0));
        service.join(TICKETING, MEMBER);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.join(TICKETING, 99L))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    /** 판매 종료는 캐시한 종료 시각으로 요청마다 비교한다 (캐시가 살아 있어도 종료 뒤에는 CLOSED) */
    @Test
    void saleTimesAreCheckedPerRequestAgainstTheCachedRoom() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findRoom(TICKETING)).thenReturn(new Room(TICKETING, now.minusHours(2), now.minusHours(1), 99L));

        assertThat(service.join(TICKETING, MEMBER).state()).isEqualTo(State.CLOSED);
        assertThat(service.join(TICKETING, MEMBER).state()).isEqualTo(State.CLOSED);
        verify(repository, never()).status(anyLong(), anyLong(), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong());

        when(mapper.findRoom(12L)).thenReturn(new Room(12L, now.plusHours(1), now.plusHours(2), 99L));
        assertThat(service.join(12L, MEMBER).state()).isEqualTo(State.NOT_OPEN);
    }

    /** 정책: 오픈 10분 전부터 줄을 서고, 입장은 오픈 시각부터 (TKT-9) */
    @Test
    void joinBeforeOpenWithinTheEntryWindowQueuesButIsNotAdmitted() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findRoom(12L)).thenReturn(new Room(12L, now.plusMinutes(5), now.plusHours(2), 99L));
        // 첫 입장 몫이 비어 있는 맨 앞 순번이라도 오픈 전에는 입장시키지 않는다
        when(repository.status(eq(12L), eq(MEMBER), anyLong(), eq(true), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 0, 0, 0, 0));

        TicketingWaitingStatus status = service.join(12L, MEMBER);

        assertThat(status.state()).isEqualTo(State.WAITING);
        assertThat(status.estimatedWaitSeconds()).isBetween(295L, 302L);
        assertThat(status.pollAfterSeconds()).isEqualTo(5);
        verify(repository).rememberRoom(eq(12L), anyLong());
        verify(repository, never()).admit(anyLong(), anyLong(), anyInt(), anyInt(), anyLong(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void joinEarlierThanTheEntryWindowIsStillNotOpen() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findRoom(12L)).thenReturn(new Room(12L,
                now.plusMinutes(Policy.WAITING_ROOM_ENTRY_BEFORE_MINUTES).plusMinutes(1), now.plusHours(2), 99L));

        assertThat(service.join(12L, MEMBER).state()).isEqualTo(State.NOT_OPEN);
        verify(repository, never()).status(anyLong(), anyLong(), anyLong(), anyBoolean(), anyLong(), anyLong(), anyLong());
    }

    @Test
    void statusBeforeOpenEstimatesFromTheOpeningTime() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findRoom(12L)).thenReturn(new Room(12L, now.plusMinutes(5), now.plusHours(2), 99L));
        when(repository.status(eq(12L), eq(MEMBER), anyLong(), eq(false), anyLong(), anyLong(), anyLong()))
                .thenReturn(new Snapshot(State.WAITING, 0, 0, 0, 0));

        TicketingWaitingStatus status = service.status(12L, MEMBER);

        assertThat(status.estimatedWaitSeconds()).isBetween(295L, 302L);
        assertThat(status.pollAfterSeconds()).isEqualTo(5);
    }

    /** 공개된 일반예매 회차(대기실 없음)는 CLOSED이고 캐시한다 */
    @Test
    void aPublishedRoundWithoutWaitingRoomIsCachedAsClosed() {
        when(mapper.findRoom(13L)).thenReturn(null);
        when(mapper.existsPublishedTicketing(13L)).thenReturn(true);

        assertThat(service.join(13L, MEMBER).state()).isEqualTo(State.CLOSED);
        assertThat(service.join(13L, MEMBER).state()).isEqualTo(State.CLOSED);
        verify(mapper).findRoom(13L);
        verify(mapper).existsPublishedTicketing(13L);
    }

    /** [T-18] BBC-2: 없거나 공개되지 않은 회차의 대기실 입장은 200 CLOSED가 아니라 404 (캐시한다) */
    @Test
    void aMissingOrUnpublishedRoundIsNotFound() {
        when(mapper.findRoom(14L)).thenReturn(null);
        when(mapper.existsPublishedTicketing(14L)).thenReturn(false);

        for (int i = 0; i < 2; i++) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.join(14L, MEMBER))
                    .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode().value()).isEqualTo(404));
        }
        verify(mapper).findRoom(14L);
        verify(mapper).existsPublishedTicketing(14L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLotteryRoundIsRejectedFromTheCachedFlag() {
        TicketingSaleHook hook = mock(TicketingSaleHook.class);
        when(hook.allowsWaitingRoom(TICKETING)).thenReturn(false);
        ObjectProvider<TicketingSaleHook> hooks = mock(ObjectProvider.class);
        when(hooks.orderedStream()).thenAnswer(invocation -> Stream.of(hook));
        service = new TicketingWaitingRoomService(mapper, repository, hooks, admissionRate);

        for (int i = 0; i < 2; i++) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.join(TICKETING, MEMBER))
                    .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,
                            e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        }
        verify(hook).allowsWaitingRoom(TICKETING);
    }
}
