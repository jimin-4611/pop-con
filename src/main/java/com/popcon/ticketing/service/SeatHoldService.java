package com.popcon.ticketing.service;

import com.popcon.common.cache.TtlCache;
import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.SeatPosition;
import com.popcon.ticketing.domain.SeatSuggestion;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.dto.BookingDtos.SeatStatus;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.ticketing.repository.SeatHoldLock;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongFunction;

/**
 * [T-06] 좌석 선점. Redis로 빠르게 거른 뒤(요청 빈도, 대기실 입장 상태) DB 트랜잭션에서 좌석을 잠근다.
 * DB 트랜잭션 전에 거르므로 커넥션을 잡지 않고 돌려보내는 요청이 많아진다.
 * <p>좌석 현황 조회는 화면이 계속 다시 묻는(폴링) 요청이라 서버 메모리에 잠깐 캐시한다 ({@link TtlCache}).
 * 화면이 {@link Policy#SEAT_STATUS_CACHE_MILLIS}만큼 늦게 볼 수 있지만, 선점은 캐시를 쓰지 않고 DB 잠금으로 정하므로
 * 늦게 본 좌석을 눌러도 중복 선점은 생기지 않는다 (이미 잡힌 좌석이면 409와 대체 좌석).
 */
@Service
@Profile("cluster")
public class SeatHoldService {
    private final TicketingBookingMapper mapper;
    private final TicketingWaitingRoomRepository waitingRoom;
    private final BookingGuardRepository guard;
    private final SeatHoldWriter writer;
    private final SeatHoldLock seatHoldLock;

    /** 좌석 현황 조회 전용 회차 정보. 선점(hold)은 쓰지 않는다 (판매 시간·매수 제한은 매번 DB에서 읽는다) */
    private final TtlCache<Long, BookingTicketing> ticketingForSeatMap = new TtlCache<>(
            Duration.ofMillis(Policy.SEAT_STATUS_TICKETING_CACHE_MILLIS), Policy.TICKETING_CACHE_MAX_ENTRIES);
    /** 배치도별 좌석 상태 목록. 동시에 온 조회는 DB를 한 번만 읽는다 */
    private final TtlCache<Long, List<SeatStatus>> seatStatusesByLayout = new TtlCache<>(
            Duration.ofMillis(Policy.SEAT_STATUS_CACHE_MILLIS), Policy.TICKETING_CACHE_MAX_ENTRIES);

    public SeatHoldService(TicketingBookingMapper mapper, TicketingWaitingRoomRepository waitingRoom,
                           BookingGuardRepository guard, SeatHoldWriter writer) {
        this(mapper, waitingRoom, guard, writer, SeatHoldLock.noop());
    }

    @Autowired
    public SeatHoldService(TicketingBookingMapper mapper, TicketingWaitingRoomRepository waitingRoom,
                           BookingGuardRepository guard, SeatHoldWriter writer, SeatHoldLock seatHoldLock) {
        this.mapper = mapper;
        this.waitingRoom = waitingRoom;
        this.guard = guard;
        this.writer = writer;
        this.seatHoldLock = seatHoldLock;
    }

    public List<SeatStatus> seatStatuses(long ticketingId, long memberId) {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        // 판매 시간은 캐시한 시각으로 요청마다 비교한다 (오픈·종료 순간이 캐시 때문에 늦어지지 않는다)
        BookingTicketing ticketing = admittedOpenTicketing(ticketingId, memberId, System.currentTimeMillis(), now,
                id -> ticketingForSeatMap.get(id, mapper::findBookingTicketing));
        return seatStatusesByLayout.get(ticketing.layoutId(),
                layoutId -> Collections.unmodifiableList(mapper.findSeatStatuses(layoutId, now)));
    }

    public HoldResponse hold(long ticketingId, long memberId, List<Long> requestedSeatIds) {
        long nowMillis = System.currentTimeMillis();
        if (!guard.tryAcquireHoldRate(memberId, nowMillis)) {
            throw new BookingException(HttpStatus.TOO_MANY_REQUESTS,
                    "좌석 선택 요청이 너무 잦아요. " + Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        BookingTicketing ticketing = admittedOpenTicketing(ticketingId, memberId, nowMillis, now,
                mapper::findBookingTicketing);
        if (ticketing.ownerMemberId() != null && ticketing.ownerMemberId() == memberId) {
            throw new BookingException(HttpStatus.FORBIDDEN, "자기 행사는 예매할 수 없어요.");
        }
        List<Long> seatIds = requestedSeatIds == null ? List.of()
                : requestedSeatIds.stream().distinct().sorted().toList();
        if (seatIds.isEmpty()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "좌석을 선택해 주세요.");
        }
        if (seatIds.size() > ticketing.maxPerMember()) {
            throw new BookingException(HttpStatus.BAD_REQUEST,
                    "한 번에 최대 " + ticketing.maxPerMember() + "매까지 선택할 수 있어요.");
        }
        // [T-06] 1차 문지기: Redis 분산 락으로 인기 좌석 동시 경합 요청을 DB 트랜잭션 전에 빠르게 409 컷한다
        String lockToken = seatHoldLock.tryAcquire(ticketing.layoutId(), seatIds);
        if (lockToken == null) {
            throw new SeatTakenException("다른 분이 지금 이 좌석을 고르고 있어요.", seatIds)
                    .withSuggestions(suggest(ticketing.layoutId(), seatIds, seatIds));
        }
        try {
            return writer.hold(ticketing, memberId, seatIds, now);
        } catch (SeatTakenException e) {
            // 선점 트랜잭션이 롤백된 뒤라 잠금 없이 고른다. 실패한 회원이 전체 좌석을 다시 받지 않게 대안을 같이 준다
            throw e.withSuggestions(suggest(ticketing.layoutId(), seatIds, e.takenSeatIds()));
        } finally {
            seatHoldLock.release(ticketing.layoutId(), seatIds, lockToken);
        }
    }

    /** [T-06] 같은 가격의 빈 좌석 중 원래 고른 자리 가까이에서, 붙은 좌석 묶음을 먼저 권한다 */
    List<Long> suggest(long layoutId, List<Long> requested, List<Long> taken) {
        List<SeatPosition> picked = mapper.findSeatPositions(layoutId, requested);
        if (picked.isEmpty()) return List.of();
        double row = picked.stream().mapToInt(SeatPosition::gridRow).average().orElseThrow();
        double column = picked.stream().mapToInt(SeatPosition::gridColumn).average().orElseThrow();
        List<Integer> prices = picked.stream().map(SeatPosition::price).distinct().toList();
        List<SeatPosition> near = mapper.findAvailableSeatsNear(layoutId, prices, row, column,
                Policy.SEAT_SUGGESTION_CANDIDATES);
        Set<Long> exclude = new HashSet<>(requested);
        exclude.addAll(taken);
        return SeatSuggestion.pick(near, exclude, requested.size(), row, column, ThreadLocalRandom.current());
    }

    /**
     * [T-18] 티켓팅은 대기실을 통과한 회원만 받는다. 입장 여부는 Redis로 본다.
     * 없거나 공개되지 않은 회차(심사 중·숨김 등)는 입장 여부와 관계없이 404다.
     * 입장 기록이 없으면 일반예매(use_waiting_room = 0)인지 보고, 일반예매면 대기실 없이 통과시킨다.
     * 대기실 회차인데 입장 상태가 아니면, 입장 시간이 지난 경우와 아직 입장하지 않은 경우의 안내를 나눈다.
     * 그다음 판매 시간(오픈 ~ 종료)을 확인한다. 회차 정보는 요청당 한 번만 읽어 두 확인에 같이 쓴다.
     */
    private BookingTicketing admittedOpenTicketing(long ticketingId, long memberId, long nowMillis, LocalDateTime now,
                                                   LongFunction<BookingTicketing> finder) {
        boolean admitted = waitingRoom.isAdmitted(ticketingId, memberId, nowMillis);
        BookingTicketing ticketing = finder.apply(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        if (!admitted && ticketing.useWaitingRoom()) {
            throw new BookingException(HttpStatus.FORBIDDEN,
                    waitingRoom.hasExpiredAdmission(ticketingId, memberId, nowMillis)
                            ? "입장 시간이 지났어요. 대기실에서 다시 입장해 주세요."
                            : "대기실에 먼저 입장해 주세요.");
        }
        if (now.isBefore(ticketing.opensAt())) throw new BookingException(HttpStatus.CONFLICT, "아직 예매 오픈 전이에요.");
        if (!now.isBefore(ticketing.closesAt())) throw new BookingException(HttpStatus.CONFLICT, "판매가 종료됐어요.");
        return ticketing;
    }
}
