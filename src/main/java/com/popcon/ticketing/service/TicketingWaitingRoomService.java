package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.TicketingWaitingStatus;
import com.popcon.ticketing.dto.TicketingWaitingStatus.State;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository.Snapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;

/** [T-18] 티켓팅 대기실. 실습 방과 키를 분리하고 판매 시간은 DB를 기준으로 판단한다. */
@Service
public class TicketingWaitingRoomService {
    private static final int INITIAL_LIMIT = 50;
    private static final int BATCH_LIMIT = 8;
    private static final long BATCH_INTERVAL = Duration.ofSeconds(8).toMillis();
    private static final long ADMISSION_TTL = Duration.ofMinutes(10).toMillis();
    private static final long HEARTBEAT_TIMEOUT = Duration.ofSeconds(45).toMillis();
    private static final long SCHEDULER_DELAY = 1_000L;

    private final TicketingWaitingRoomMapper mapper;
    private final TicketingWaitingRoomRepository repository;
    /** [L] 공통 규칙 6: 추첨 회차는 대기실을 쓰지 않는다 (빈이 없으면 예전과 같다) */
    private final ObjectProvider<TicketingSaleHook> saleHooks;

    public TicketingWaitingRoomService(TicketingWaitingRoomMapper mapper, TicketingWaitingRoomRepository repository,
                                       ObjectProvider<TicketingSaleHook> saleHooks) {
        this.mapper = mapper;
        this.repository = repository;
        this.saleHooks = saleHooks;
    }

    public TicketingWaitingStatus join(long ticketingId, long memberId) {
        var room = mapper.findRoom(ticketingId);
        if (room == null) return TicketingWaitingStatus.terminal(State.CLOSED);
        if (room.ownerMemberId() != null && room.ownerMemberId() == memberId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (saleHooks.orderedStream().anyMatch(hook -> !hook.allowsWaitingRoom(ticketingId))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "추첨으로 판매하는 행사예요.");
        }
        long now = System.currentTimeMillis();
        long closesAt = epochMillis(room.closesAt());
        if (now < epochMillis(room.opensAt())) return TicketingWaitingStatus.terminal(State.NOT_OPEN);
        if (now >= closesAt) return TicketingWaitingStatus.terminal(State.CLOSED);

        var snapshot = repository.status(ticketingId, memberId, now, true, closesAt,
                ADMISSION_TTL, HEARTBEAT_TIMEOUT);
        if (snapshot.state() == State.WAITING) repository.rememberRoom(ticketingId, closesAt);
        return response(snapshot, now);
    }

    public TicketingWaitingStatus status(long ticketingId, long memberId) {
        long now = System.currentTimeMillis();
        return response(repository.status(ticketingId, memberId, now, false, 0,
                ADMISSION_TTL, HEARTBEAT_TIMEOUT), now);
    }

    @Scheduled(fixedDelay = SCHEDULER_DELAY)
    public void admitQueuedMembers() {
        long now = System.currentTimeMillis();
        var rooms = repository.activeRoomIds(now);
        if (rooms.isEmpty()) return;

        for (var room : mapper.findOpenRooms(LocalDateTime.now(Policy.ZONE))) {
            if (!rooms.contains(Long.toString(room.ticketingId()))) continue;
            repository.admit(room.ticketingId(), System.currentTimeMillis(), INITIAL_LIMIT, BATCH_LIMIT,
                    BATCH_INTERVAL, ADMISSION_TTL, HEARTBEAT_TIMEOUT, epochMillis(room.closesAt()));
        }
    }

    private static TicketingWaitingStatus response(Snapshot snapshot, long now) {
        if (snapshot.state() != State.WAITING) return TicketingWaitingStatus.terminal(snapshot.state());

        long rank = snapshot.rank();
        int pollSeconds = rank < 10 ? 5 : rank < 100 ? 10 : 20;
        long initialRemaining = Math.max(0, INITIAL_LIMIT - snapshot.initialAdmitted());
        long waitMillis = initialRemaining > 0
                ? (rank < initialRemaining ? 0 : (1 + (rank - initialRemaining) / BATCH_LIMIT) * BATCH_INTERVAL)
                : Math.max(0, snapshot.nextAt() - now) + (rank / BATCH_LIMIT) * BATCH_INTERVAL;
        long estimatedSeconds = (waitMillis + SCHEDULER_DELAY + 999) / 1_000;
        return new TicketingWaitingStatus(State.WAITING, rank, pollSeconds, estimatedSeconds);
    }

    private static long epochMillis(LocalDateTime dateTime) {
        return dateTime.atZone(Policy.ZONE).toInstant().toEpochMilli();
    }
}
