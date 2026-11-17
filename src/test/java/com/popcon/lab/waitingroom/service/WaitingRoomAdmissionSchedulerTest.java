package com.popcon.lab.waitingroom.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.popcon.lab.waitingroom.dto.PracticeEvent;
import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class WaitingRoomAdmissionSchedulerTest {

    @Test
    void registeredEventsOpenIndependentlyAtTheirOwnTimes() {
        var service = mock(WaitingRoomLessonService.class);
        var clock = mock(Clock.class);
        var scheduler = new WaitingRoomAdmissionScheduler(service, clock);
        var opening = Instant.parse("2026-11-18T04:00:00Z");
        var first = scheduler.registerEvent("첫 공연", opening);
        var second = scheduler.registerEvent("둘째 공연", opening.plusSeconds(4));
        when(service.admitUpTo(first.roomId(), 50)).thenReturn(50);
        when(service.admitUpTo(second.roomId(), 50)).thenReturn(50);

        assertThat(first.roomId()).isNotEqualTo(second.roomId());
        when(clock.instant()).thenReturn(opening.minusMillis(1));
        scheduler.admitBatch();
        verifyNoInteractions(service);

        when(clock.instant()).thenReturn(opening);
        scheduler.admitBatch();
        verify(service).admitUpTo(first.roomId(), 50);
        assertThat(scheduler.events()).extracting(PracticeEvent::opened)
                .containsExactly(true, false);
        verifyNoMoreInteractions(service);

        when(clock.instant()).thenReturn(opening.plusSeconds(4));
        scheduler.admitBatch();
        verify(service).admitUpTo(second.roomId(), 50);
        assertThat(scheduler.events()).extracting(PracticeEvent::opened)
                .containsExactly(true, true);
        verifyNoMoreInteractions(service);
    }

    @Test
    @Timeout(10)
    void opensOnceWhenDueAndAdmitsRegularBatchesAfterEightSeconds() throws Exception {
        var service = mock(WaitingRoomLessonService.class);
        var clock = mock(Clock.class);
        var scheduler = new WaitingRoomAdmissionScheduler(service, clock);
        var opening = Instant.parse("2026-11-18T04:00:00Z");
        when(service.admitUpTo(42L, 50)).thenReturn(50);

        when(clock.instant()).thenReturn(opening.minusMillis(1));
        assertThat(scheduler.scheduleOpening(42L, opening))
                .isEqualTo(WaitingRoomAdmissionScheduler.OpeningResult.SCHEDULED);
        scheduler.admitBatch();
        verifyNoInteractions(service);

        when(clock.instant()).thenReturn(opening);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var calls = IntStream.range(0, 100).mapToObj(i -> executor.submit(() -> {
                start.await();
                scheduler.admitBatch();
                return null;
            })).toList();
            start.countDown();
            for (Future<?> call : calls) {
                call.get();
            }
        }
        verify(service).admitUpTo(42L, 50);
        assertThat(scheduler.scheduleOpening(42L, opening.plusSeconds(60)))
                .isEqualTo(WaitingRoomAdmissionScheduler.OpeningResult.ALREADY_OPEN);

        when(clock.instant()).thenReturn(opening.plusSeconds(7));
        scheduler.admitBatch();
        verifyNoMoreInteractions(service);

        when(clock.instant()).thenReturn(opening.plusSeconds(8));
        scheduler.admitBatch();
        scheduler.admitBatch();
        verify(service).admitUpTo(42L, 8);
        verifyNoMoreInteractions(service);
    }

    @Test
    void onlySwitchesToRegularAdmissionAfterFiftyPeopleHaveEntered() {
        var service = mock(WaitingRoomLessonService.class);
        var clock = mock(Clock.class);
        var scheduler = new WaitingRoomAdmissionScheduler(service, clock);
        var opening = Instant.parse("2026-11-18T04:00:00Z");
        var room = scheduler.registerEvent("실습 공연", opening.plusSeconds(30));
        assertThat(scheduler.scheduleOpening(room.roomId(), opening))
                .isEqualTo(WaitingRoomAdmissionScheduler.OpeningResult.SCHEDULED);
        when(service.admitUpTo(room.roomId(), 50)).thenReturn(0, 12);
        when(service.admitUpTo(room.roomId(), 38)).thenReturn(38);

        when(clock.instant()).thenReturn(opening, opening.plusSeconds(1),
                opening.plusSeconds(2), opening.plusSeconds(2));
        scheduler.admitBatch();
        scheduler.admitBatch();
        scheduler.admitBatch();
        verify(service, org.mockito.Mockito.times(2)).admitUpTo(room.roomId(), 50);
        verify(service).admitUpTo(room.roomId(), 38);

        when(clock.instant()).thenReturn(opening.plusSeconds(9));
        scheduler.admitBatch();
        verifyNoMoreInteractions(service);

        when(clock.instant()).thenReturn(opening.plusSeconds(10));
        scheduler.admitBatch();
        verify(service).admitUpTo(room.roomId(), 8);
        verifyNoMoreInteractions(service);
    }
}
