package com.popcon.lab.waitingroom;

import java.time.Clock;
import java.time.Instant;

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
    private Instant opensAt;
    private Instant nextAdmissionAt;

    @Autowired
    public WaitingRoomAdmissionScheduler(WaitingRoomLessonService service) {
        this(service, Clock.systemUTC());
    }

    WaitingRoomAdmissionScheduler(WaitingRoomLessonService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    public synchronized boolean scheduleOpening(Instant opensAt) {
        if (nextAdmissionAt != null) {
            return false;
        }

        this.opensAt = opensAt;
        return true;
    }

    @Scheduled(fixedDelay = 1_000)
    public synchronized void admitBatch() {
        Instant now = clock.instant();

        if (opensAt == null || now.isBefore(opensAt)) {
            return;
        }

        boolean firstBatch = nextAdmissionAt == null;
        if (!firstBatch && now.isBefore(nextAdmissionAt)) {
            return;
        }

        try {
            service.admitUpTo(ROOM_ID, firstBatch ? INITIAL_ADMISSION_LIMIT : REGULAR_ADMISSION_LIMIT);
        } finally {
            nextAdmissionAt = clock.instant().plusSeconds(ADMISSION_INTERVAL_SECONDS);
        }
    }
}
