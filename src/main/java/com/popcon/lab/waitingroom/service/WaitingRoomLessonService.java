package com.popcon.lab.waitingroom.service;

import com.popcon.lab.waitingroom.dto.WaitingStatus;
import com.popcon.lab.waitingroom.repository.WaitingRoomLessonRepository;
import java.time.Duration;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** T-18 lesson flow for joining, checking rank and admitting the head of the room. */
@Service
public class WaitingRoomLessonService {

    private static final Duration ADMISSION_TTL = Duration.ofMinutes(10);

    private final WaitingRoomLessonRepository repository;

    public WaitingRoomLessonService(WaitingRoomLessonRepository repository) {
        this.repository = repository;
    }

    public void join(String memberId, long roomId) {
        if (!hasadmit(memberId, roomId)) {
            repository.enqueue(roomId, memberId);
        }
    }

    public WaitingStatus getPeopleAhead(String memberId, long roomId) {
        if (hasadmit(memberId, roomId)) {
            return new WaitingStatus("ADMITTED", null, null);
        }

        Long rank = repository.rank(roomId, memberId);
        if (rank == null) {
            String state = hasadmit(memberId, roomId) ? "ADMITTED" : "IDLE";
            return new WaitingStatus(state, null, null);
        }

        if (rank < 10) {
            return new WaitingStatus("WAITING", rank, 5);
        }
        if (rank < 100) {
            return new WaitingStatus("WAITING", rank, 10);
        }
        return new WaitingStatus("WAITING", rank, 20);
    }

    public String findmember(long roomId) {
        return repository.firstMember(roomId);
    }

    public String settoken(long roomId) {
        String memberId = findmember(roomId);
        if (memberId == null) {
            return null;
        }

        String token = UUID.randomUUID().toString();
        if (!repository.saveAdmission(roomId, memberId, token, ADMISSION_TTL)) {
            return null;
        }

        repository.remove(roomId, memberId);
        return token;
    }

    public int admitUpTo(long roomId, int maxPeople) {
        int admitted = 0;
        while (admitted < maxPeople && settoken(roomId) != null) {
            admitted++;
        }
        return admitted;
    }

    public boolean hasadmit(String memberId, long roomId) {
        return repository.hasAdmission(roomId, memberId);
    }
}
