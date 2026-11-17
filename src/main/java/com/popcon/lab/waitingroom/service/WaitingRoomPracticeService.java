package com.popcon.lab.waitingroom.service;

import com.popcon.lab.waitingroom.dto.PracticeQueueStatus;
import com.popcon.lab.waitingroom.dto.PracticeQueueStatus.State;
import com.popcon.lab.waitingroom.repository.WaitingRoomPracticeRepository;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** T-18 Lua practice flow for joining, reading and admitting members. */
@Service
@Profile("waiting-room-practice")
public class WaitingRoomPracticeService {

    private static final Duration ADMISSION_TTL = Duration.ofMinutes(10);

    private final WaitingRoomPracticeRepository repository;

    public WaitingRoomPracticeService(WaitingRoomPracticeRepository repository) {
        this.repository = repository;
    }

    public PracticeQueueStatus join(long scheduleId, long memberId) {
        return readStatus(scheduleId, memberId, "join");
    }

    public PracticeQueueStatus status(long scheduleId, long memberId) {
        return readStatus(scheduleId, memberId, "read");
    }

    /** A concurrent caller may take the same head first. */
    public Optional<Long> admitNext(long scheduleId) {
        String member = repository.firstMember(scheduleId);
        if (member == null) {
            return Optional.empty();
        }

        long memberId = Long.parseLong(member);
        String token = UUID.randomUUID().toString();
        return repository.admit(scheduleId, memberId, token, ADMISSION_TTL)
                ? Optional.of(memberId) : Optional.empty();
    }

    public boolean hasAdmission(long scheduleId, long memberId, String token) {
        return token != null && token.equals(repository.admissionToken(scheduleId, memberId));
    }

    private PracticeQueueStatus readStatus(long scheduleId, long memberId, String operation) {
        List<?> result = repository.readStatus(scheduleId, memberId, operation);
        State state = State.valueOf((String) result.getFirst());
        return switch (state) {
            case IDLE -> new PracticeQueueStatus(state, null, null, null);
            case WAITING -> new PracticeQueueStatus(state, (Long) result.get(1), null, null);
            case ADMITTED -> new PracticeQueueStatus(state, null, (String) result.get(1), (Long) result.get(2));
        };
    }
}
