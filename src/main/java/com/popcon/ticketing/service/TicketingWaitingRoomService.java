package com.popcon.ticketing.service;

import com.popcon.common.cache.TtlCache;
import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Pace;
import com.popcon.ticketing.dto.TicketingWaitingStatus;
import com.popcon.ticketing.dto.TicketingWaitingStatus.State;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper.Room;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository.Snapshot;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * [T-18] 티켓팅 대기실. 실습 방과 키를 분리하고 판매 시간은 DB를 기준으로 판단한다.
 * 오픈 직후 정해진 인원을 바로 들여보내고, 이후 배치 인원은 서버 부하로 정한 입장 속도({@link AdmissionRateService})를 따른다.
 */
@Service
public class TicketingWaitingRoomService {
    private static final int INITIAL_LIMIT = Policy.WAITING_ROOM_INITIAL_ADMISSION;
    private static final long ADMISSION_TTL = Duration.ofMinutes(Policy.WAITING_ROOM_ADMISSION_MINUTES).toMillis();
    private static final long HEARTBEAT_TIMEOUT = Duration.ofSeconds(Policy.WAITING_ROOM_HEARTBEAT_TIMEOUT_SECONDS).toMillis();
    private static final long ENTRY_BEFORE_OPEN = Duration.ofMinutes(Policy.WAITING_ROOM_ENTRY_BEFORE_MINUTES).toMillis();
    private static final long SCHEDULER_DELAY = 1_000L;

    private final TicketingWaitingRoomMapper mapper;
    private final TicketingWaitingRoomRepository repository;
    /** [L] 공통 규칙 6: 추첨 회차는 대기실을 쓰지 않는다 (빈이 없으면 예전과 같다) */
    private final ObjectProvider<TicketingSaleHook> saleHooks;
    private final AdmissionRateService admissionRate;

    /**
     * 입장 요청용 방 설정 (오픈·종료 시각, 소유자, 추첨 회차 여부). 오픈 순간에 입장 요청이 한꺼번에 몰리므로
     * 요청마다 DB를 읽지 않고 잠깐 캐시한다. 동시에 온 요청은 DB를 한 번만 읽는다. 없는 회차(null)도 캐시한다.
     * 오픈 전·판매 종료 판단은 캐시한 시각으로 요청마다 다시 한다 (공통 규칙 1, 7).
     */
    private final TtlCache<Long, JoinConfig> joinConfigs = new TtlCache<>(
            Duration.ofMillis(Policy.WAITING_ROOM_CONFIG_CACHE_MILLIS), Policy.TICKETING_CACHE_MAX_ENTRIES);

    /**
     * room: 대기실 설정. 공개된 회차지만 대기실을 쓰지 않으면(일반예매) null.
     * allowed: 판매 훅이 대기실을 허락하는지 (추첨 회차면 false, 공통 규칙 6)
     */
    private record JoinConfig(Room room, boolean allowed) {}

    /** 공개된 회차지만 대기실이 없음 (일반예매). join은 CLOSED */
    private static final JoinConfig NO_ROOM = new JoinConfig(null, false);

    public TicketingWaitingRoomService(TicketingWaitingRoomMapper mapper, TicketingWaitingRoomRepository repository,
                                       ObjectProvider<TicketingSaleHook> saleHooks, AdmissionRateService admissionRate) {
        this.mapper = mapper;
        this.repository = repository;
        this.saleHooks = saleHooks;
        this.admissionRate = admissionRate;
    }

    public TicketingWaitingStatus join(long ticketingId, long memberId) {
        JoinConfig config = joinConfigs.get(ticketingId, this::loadJoinConfig);
        // 없거나 공개되지 않은 회차는 404, 대기실을 쓰지 않는 회차는 CLOSED
        if (config == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        if (config.room() == null) return TicketingWaitingStatus.terminal(State.CLOSED);
        Room room = config.room();
        if (room.ownerMemberId() != null && room.ownerMemberId() == memberId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!config.allowed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "추첨으로 판매하는 행사예요.");
        }
        long now = System.currentTimeMillis();
        long opensAt = epochMillis(room.opensAt());
        long closesAt = epochMillis(room.closesAt());
        if (now < opensAt - ENTRY_BEFORE_OPEN) return TicketingWaitingStatus.terminal(State.NOT_OPEN);
        if (now >= closesAt) return TicketingWaitingStatus.terminal(State.CLOSED);

        var snapshot = repository.status(ticketingId, memberId, now, true, closesAt,
                ADMISSION_TTL, HEARTBEAT_TIMEOUT);
        if (snapshot.state() == State.WAITING) {
            repository.rememberRoom(ticketingId, closesAt);
            // 지금 입장 몫 안에 드는 회원은 스케줄러(1초)와 첫 상태 확인을 기다리지 않게 바로 입장시킨다.
            // 순서와 한도는 스케줄러와 같은 admit 스크립트가 지키므로 앞사람을 건너뛰지 않는다.
            // 오픈 전에는 줄만 세운다 (waitMillis가 오픈 시각까지 남은 시간을 더한다)
            Pace pace = admissionRate.pace();
            if (waitMillis(snapshot, now, opensAt, pace) == 0) {
                repository.admit(ticketingId, now, INITIAL_LIMIT, pace.batch(), pace.intervalMillis(),
                        ADMISSION_TTL, HEARTBEAT_TIMEOUT, closesAt);
                snapshot = repository.status(ticketingId, memberId, now, false, 0,
                        ADMISSION_TTL, HEARTBEAT_TIMEOUT);
            }
        }
        return response(snapshot, now, opensAt);
    }

    /** 없거나 공개되지 않은 회차면 null, 대기실을 쓰지 않는 회차면 {@link #NO_ROOM} (훅은 묻지 않는다) */
    private JoinConfig loadJoinConfig(long ticketingId) {
        Room room = mapper.findRoom(ticketingId);
        if (room == null) return mapper.existsPublishedTicketing(ticketingId) ? NO_ROOM : null;
        boolean allowed = saleHooks.orderedStream().allMatch(hook -> hook.allowsWaitingRoom(ticketingId));
        return new JoinConfig(room, allowed);
    }

    public TicketingWaitingStatus status(long ticketingId, long memberId) {
        long now = System.currentTimeMillis();
        Snapshot snapshot = repository.status(ticketingId, memberId, now, false, 0, ADMISSION_TTL, HEARTBEAT_TIMEOUT);
        return response(snapshot, now, snapshot.state() == State.WAITING ? opensAt(ticketingId) : 0);
    }

    /** 예상 입장 시간 계산용 오픈 시각. 방이 없으면 0 (오픈 시각을 기다리지 않는다) */
    private long opensAt(long ticketingId) {
        JoinConfig config = joinConfigs.get(ticketingId, this::loadJoinConfig);
        return config == null || config.room() == null ? 0 : epochMillis(config.room().opensAt());
    }

    @Scheduled(fixedDelay = SCHEDULER_DELAY)
    public void admitQueuedMembers() {
        var rooms = admissionRate.admittableRooms(System.currentTimeMillis());
        if (rooms.isEmpty()) return;

        Pace pace = admissionRate.pace();
        for (var room : rooms) {
            repository.admit(room.ticketingId(), System.currentTimeMillis(), INITIAL_LIMIT, pace.batch(),
                    pace.intervalMillis(), ADMISSION_TTL, HEARTBEAT_TIMEOUT, epochMillis(room.closesAt()));
        }
    }

    private TicketingWaitingStatus response(Snapshot snapshot, long now, long opensAt) {
        if (snapshot.state() != State.WAITING) return TicketingWaitingStatus.terminal(snapshot.state());

        long rank = snapshot.rank();
        // 입장 속도가 바뀌면 예상 시간도 바뀐다. 지금 속도 기준으로 다시 계산한다
        long estimatedSeconds = (waitMillis(snapshot, now, opensAt, admissionRate.pace()) + SCHEDULER_DELAY + 999) / 1_000;
        // 뒤쪽은 서버 부하를 줄이려 드물게, 입장이 가까우면 예상 시각에 맞춰 (최소 1초) 다시 묻게 한다
        long tierSeconds = rank < 10 ? 5 : rank < 100 ? 10 : 20;
        int pollSeconds = (int) Math.max(1, Math.min(tierSeconds, estimatedSeconds));
        return new TicketingWaitingStatus(State.WAITING, rank, pollSeconds, estimatedSeconds);
    }

    /** 다음 admit 실행에서 입장하면 0 (오픈 뒤이고, 첫 입장 몫이 남았거나 배치 시각이 됐고 이번 배치 안의 순번) */
    private static long waitMillis(Snapshot snapshot, long now, long opensAt, Pace pace) {
        long resumeAt = Math.max(Math.max(now, opensAt), snapshot.recoveryUntil());
        long rank = snapshot.rank();
        int batch = pace.batch();
        long interval = pace.intervalMillis();
        long initialRemaining = Math.max(0, INITIAL_LIMIT - snapshot.initialAdmitted());
        long queueDelay = initialRemaining > 0
                ? (rank < initialRemaining ? 0 : (1 + (rank - initialRemaining) / batch) * interval)
                : Math.max(0, snapshot.nextAt() - resumeAt) + (rank / batch) * interval;
        return (resumeAt - now) + queueDelay;
    }

    private static long epochMillis(LocalDateTime dateTime) {
        return dateTime.atZone(Policy.ZONE).toInstant().toEpochMilli();
    }
}
