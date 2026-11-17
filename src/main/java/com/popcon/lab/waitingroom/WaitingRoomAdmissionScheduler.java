package com.popcon.lab.waitingroom;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@Profile("waiting-room-practice")
public class WaitingRoomAdmissionScheduler {

    private static final long ROOM_ID = 42L;
    private static final int INITIAL_ADMISSION_LIMIT = 50;
    private static final int REGULAR_ADMISSION_LIMIT = 8;
    private static final long ADMISSION_INTERVAL_SECONDS = 8;

    private final WaitingRoomLessonService service;
    private final Clock clock;
    private final Map<Long, Opening> openings = new LinkedHashMap<>();
    private long nextRoomId;

    @Autowired
    public WaitingRoomAdmissionScheduler(WaitingRoomLessonService service) {
        this(service, Clock.systemUTC());
    }

    WaitingRoomAdmissionScheduler(WaitingRoomLessonService service, Clock clock) {
        this.service = service;
        this.clock = clock;
        nextRoomId = Math.max(ROOM_ID, clock.millis());
    }

    public synchronized OpeningResult scheduleOpening(long roomId, Instant opensAt) {
        Opening opening = openings.get(roomId);
        if (opening == null && roomId != ROOM_ID) {
            return OpeningResult.UNKNOWN_ROOM;
        }
        if (opening != null && opening.opened()) {
            return OpeningResult.ALREADY_OPEN;
        }

        String name = opening == null ? "42번 실습 회차" : opening.name();
        openings.put(roomId, new Opening(name, opensAt, false, INITIAL_ADMISSION_LIMIT, null));
        return OpeningResult.SCHEDULED;
    }

    public synchronized PracticeEvent registerEvent(String name, Instant opensAt) {
        long roomId = ++nextRoomId;
        openings.put(roomId, new Opening(name, opensAt, false, INITIAL_ADMISSION_LIMIT, null));
        return new PracticeEvent(roomId, name, opensAt, false);
    }

    public synchronized List<PracticeEvent> events() {
        return openings.entrySet().stream().map(entry -> {
            Opening opening = entry.getValue();
            return new PracticeEvent(entry.getKey(), opening.name(), opening.opensAt(), opening.opened());
        }).toList();
    }

    @Scheduled(fixedDelay = 1_000)
    public synchronized void admitBatch() {
        Instant now = clock.instant();
        for (Map.Entry<Long, Opening> entry : openings.entrySet()) {
            Opening opening = entry.getValue();
            if (now.isBefore(opening.opensAt())) {
                continue;
            }

            boolean firstBatch = opening.initialRemaining() > 0;
            if (!firstBatch && now.isBefore(opening.nextAdmissionAt())) {
                continue;
            }

            int limit = firstBatch ? opening.initialRemaining() : REGULAR_ADMISSION_LIMIT;
            int admitted = service.admitUpTo(entry.getKey(), limit);
            int initialRemaining = firstBatch ? limit - admitted : 0;
            Instant nextAdmissionAt = initialRemaining == 0 ? clock.instant().plusSeconds(ADMISSION_INTERVAL_SECONDS) : null;
            entry.setValue(new Opening(opening.name(), opening.opensAt(), true, initialRemaining, nextAdmissionAt));
        }
    }

    private record Opening(String name, Instant opensAt, boolean opened, int initialRemaining, Instant nextAdmissionAt) {
    }

    public enum OpeningResult { SCHEDULED, UNKNOWN_ROOM, ALREADY_OPEN }

    public record PracticeEvent(long roomId, String name, Instant opensAt, boolean opened) {
    }
}
