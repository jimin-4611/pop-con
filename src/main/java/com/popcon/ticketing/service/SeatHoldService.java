package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.SeatPosition;
import com.popcon.ticketing.domain.SeatSuggestion;
import com.popcon.ticketing.dto.BookingDtos.HoldResponse;
import com.popcon.ticketing.dto.BookingDtos.SeatStatus;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * [T-06] 좌석 선점. Redis로 빠르게 거른 뒤(요청 빈도, 대기실 입장 상태) DB 트랜잭션에서 좌석을 잠근다.
 * DB 트랜잭션 전에 거르므로 커넥션을 잡지 않고 돌려보내는 요청이 많아진다.
 */
@Service
@Profile("cluster")
public class SeatHoldService {
    private final TicketingBookingMapper mapper;
    private final TicketingWaitingRoomRepository waitingRoom;
    private final BookingGuardRepository guard;
    private final SeatHoldWriter writer;

    public SeatHoldService(TicketingBookingMapper mapper, TicketingWaitingRoomRepository waitingRoom,
                           BookingGuardRepository guard, SeatHoldWriter writer) {
        this.mapper = mapper;
        this.waitingRoom = waitingRoom;
        this.guard = guard;
        this.writer = writer;
    }

    public List<SeatStatus> seatStatuses(long ticketingId, long memberId) {
        requireAdmission(ticketingId, memberId, System.currentTimeMillis());
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        return mapper.findSeatStatuses(openTicketing(ticketingId, now).layoutId(), now);
    }

    public HoldResponse hold(long ticketingId, long memberId, List<Long> requestedSeatIds) {
        long nowMillis = System.currentTimeMillis();
        if (!guard.tryAcquireHoldRate(memberId, nowMillis)) {
            throw new BookingException(HttpStatus.TOO_MANY_REQUESTS,
                    "좌석 선택 요청이 너무 잦아요. " + Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        requireAdmission(ticketingId, memberId, nowMillis);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        BookingTicketing ticketing = openTicketing(ticketingId, now);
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
        try {
            return writer.hold(ticketing, memberId, seatIds, now);
        } catch (SeatTakenException e) {
            // 선점 트랜잭션이 롤백된 뒤라 잠금 없이 고른다. 실패한 회원이 전체 좌석을 다시 받지 않게 대안을 같이 준다
            throw e.withSuggestions(suggest(ticketing.layoutId(), seatIds, e.takenSeatIds()));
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
     * [T-18] 티켓팅은 대기실을 통과한 회원만 받는다. Redis 확인을 먼저 해서 입장한 회원은 DB를 더 읽지 않는다.
     * 입장 기록이 없으면 일반예매(use_waiting_room = 0)인지 보고, 일반예매면 대기실 없이 통과시킨다.
     */
    private void requireAdmission(long ticketingId, long memberId, long nowMillis) {
        if (waitingRoom.isAdmitted(ticketingId, memberId, nowMillis)) return;
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        if (ticketing != null && !ticketing.useWaitingRoom()) return;
        throw new BookingException(HttpStatus.FORBIDDEN, "입장 시간이 지났어요. 대기실에서 다시 입장해 주세요.");
    }

    private BookingTicketing openTicketing(long ticketingId, LocalDateTime now) {
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        if (now.isBefore(ticketing.opensAt())) throw new BookingException(HttpStatus.CONFLICT, "아직 예매 오픈 전이에요.");
        if (!now.isBefore(ticketing.closesAt())) throw new BookingException(HttpStatus.CONFLICT, "판매가 종료됐어요.");
        return ticketing;
    }
}
