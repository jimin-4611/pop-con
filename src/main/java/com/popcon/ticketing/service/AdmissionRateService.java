package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.AdmissionRatePolicy;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Decision;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Pace;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Verdict;
import com.popcon.ticketing.domain.ServerLoad;
import com.popcon.ticketing.dto.AdmissionStatus;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper;
import com.popcon.ticketing.mapper.TicketingWaitingRoomMapper.Room;
import com.popcon.ticketing.repository.AdmissionRateRepository;
import com.popcon.ticketing.repository.AdmissionRateRepository.RateState;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * [T-18] 서버 부하로 대기실 입장 속도를 정한다.
 * 서버마다 1초마다 자기 부하를 Redis에 보고하고, 조절 주기마다 한 대만 모든 서버의 보고를 모아 속도를 바꾼다.
 * 입장시키는 쪽({@link TicketingWaitingRoomService})은 정해진 속도를 입장 대상 회차 수로 나눠 배치 인원과 간격을 정한다.
 */
@Service
public class AdmissionRateService {
    private static final Logger log = LoggerFactory.getLogger(AdmissionRateService.class);
    private static final Duration REPORT_TTL = Duration.ofSeconds(Policy.SERVER_LOAD_REPORT_TTL_SECONDS);
    private static final Duration LEAD_HOLD = Duration.ofMillis(Policy.ADMISSION_CONTROL_INTERVAL_MILLIS - 200);
    /** 잠금은 주기보다 짧아서, 서버마다 실행 시점이 어긋나면 두 조절 사이가 주기보다 짧아질 수 있다. 스케줄러 오차만 허용한다 */
    private static final long MIN_CONTROL_GAP = Policy.ADMISSION_CONTROL_INTERVAL_MILLIS - 50;
    private static final long CACHE_MILLIS = 500;

    private final ServerLoadMonitor monitor;
    private final AdmissionRateRepository repository;
    private final TicketingWaitingRoomRepository waitingRoom;
    private final TicketingWaitingRoomMapper rooms;
    private final int fixedRate;

    private volatile RateState cached;
    private volatile long cachedAt;

    public AdmissionRateService(ServerLoadMonitor monitor, AdmissionRateRepository repository,
                                TicketingWaitingRoomRepository waitingRoom, TicketingWaitingRoomMapper rooms,
                                @Value("${popcon.waiting-room.fixed-admission-rate:0}") int fixedRate) {
        if (fixedRate < 0 || fixedRate > Policy.ADMISSION_RATE_MAX) {
            throw new IllegalArgumentException("고정 입장 속도는 0(자동)부터 " + Policy.ADMISSION_RATE_MAX + "명/초까지 설정할 수 있습니다.");
        }
        this.monitor = monitor;
        this.repository = repository;
        this.waitingRoom = waitingRoom;
        this.rooms = rooms;
        this.fixedRate = fixedRate;
    }

    /** 회차 하나의 배치 인원과 간격. 전체 속도를 마지막 조절 때의 입장 대상 회차 수로 나눈다 */
    public Pace pace() {
        RateState state = state();
        return AdmissionRatePolicy.pace(effectiveRate(state), state == null ? 1 : state.rooms());
    }

    /**
     * 지금 입장시킬 회차: 판매 중이고(DB 기준) 줄 선 사람이 있는 회차.
     * 오픈 전 대기실에 선 줄은 넣지 않는다. 속도를 나누는 회차 수와 실제로 입장시키는 회차가 같아야 한다.
     * 줄 선 회차가 없으면 DB를 읽지 않는다 (한가할 때 매초 조회하지 않게)
     */
    public List<Room> admittableRooms(long now) {
        Set<String> queued = waitingRoom.activeRoomIds(now).stream()
                .filter(id -> waitingRoom.waitingCount(Long.parseLong(id)) > 0)
                .collect(Collectors.toSet());
        if (queued.isEmpty()) return List.of();
        return rooms.findOpenRooms(LocalDateTime.ofInstant(Instant.ofEpochMilli(now), Policy.ZONE)).stream()
                .filter(room -> queued.contains(Long.toString(room.ticketingId())))
                .toList();
    }

    public int effectiveRate() {
        return effectiveRate(state());
    }

    private int effectiveRate(RateState state) {
        if (fixedRate > 0) return fixedRate;
        return state == null || Verdict.FIXED.name().equals(state.verdict())
                ? Policy.ADMISSION_RATE_START : state.rate();
    }

    @Scheduled(fixedRate = 1_000)
    public void report() {
        try {
            repository.publish(monitor.sample(System.currentTimeMillis()), REPORT_TTL);
        } catch (RuntimeException e) {
            log.debug("[T-18] 부하 보고 실패: {}", e.getMessage());
        }
    }

    @Scheduled(fixedRate = Policy.ADMISSION_CONTROL_INTERVAL_MILLIS)
    public void control() {
        try {
            control(System.currentTimeMillis());
        } catch (RuntimeException e) {
            log.warn("[T-18] 입장 속도 조절 실패: {}", e.getMessage());
        }
    }

    /** 마지막 조절 뒤 주기가 지났을 때만, 잠금을 잡은 한 대가 조절한다. 조절했으면 true */
    boolean control(long now) {
        RateState previous = repository.rate();
        if (previous != null && now - previous.updatedAt() < MIN_CONTROL_GAP) return false;
        if (!repository.tryLead(monitor.instanceId(), LEAD_HOLD)) return false;
        adjust(now);
        return true;
    }

    /** 조절 한 번. 입장 대상 회차 수, 서버 부하, 지난 속도로 다음 속도를 정해 저장한다 */
    RateState adjust(long now) {
        int rooms = admittableRooms(now).size();
        boolean demand = rooms > 0;
        RateState previous = repository.rate();
        long lastDemandAt = demand ? now : previous == null ? 0 : previous.lastDemandAt();
        int currentRate = effectiveRate(previous);
        long lastDecreaseAt = previous == null ? 0 : previous.lastDecreaseAt();
        Decision decision = fixedRate > 0
                ? new Decision(fixedRate, Verdict.FIXED, "부하 테스트 고정 속도")
                : AdmissionRatePolicy.next(currentRate, repository.recentLoads(now, REPORT_TTL),
                        demand, now - lastDemandAt, now - lastDecreaseAt);
        RateState next = new RateState(decision.rate(), decision.verdict().name(), decision.reason(),
                rooms, now, lastDemandAt, decision.rate() < currentRate ? now : lastDecreaseAt);
        repository.saveRate(next);
        cache(next, now);
        if (previous == null || previous.rate() != next.rate()) {
            log.info("[T-18] 대기실 입장 속도 {} → {}명/초 ({}, 줄 선 회차 {})",
                    previous == null ? "-" : previous.rate(), next.rate(), decision.reason(), rooms);
        }
        return next;
    }

    public AdmissionStatus status() {
        long now = System.currentTimeMillis();
        RateState state = repository.rate();
        Pace pace = AdmissionRatePolicy.pace(effectiveRate(state), state == null ? 1 : state.rooms());
        return new AdmissionStatus(
                effectiveRate(state),
                pace.batch(),
                pace.intervalMillis(),
                state == null ? null : state.verdict(),
                state == null ? null : state.reason(),
                state == null ? 0 : state.rooms(),
                state == null ? 0 : state.updatedAt(),
                repository.recentLoads(now, REPORT_TTL));
    }

    private RateState state() {
        long now = System.currentTimeMillis();
        if (now - cachedAt < CACHE_MILLIS) return cached;
        try {
            cache(repository.rate(), now);
        } catch (RuntimeException e) {
            // Redis를 못 읽으면 대기실도 동작하지 않는다. 마지막 값을 그대로 쓴다
            cachedAt = now;
        }
        return cached;
    }

    private void cache(RateState state, long now) {
        cached = state;
        cachedAt = now;
    }
}
