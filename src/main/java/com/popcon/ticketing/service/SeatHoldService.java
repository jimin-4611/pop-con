package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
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
import java.util.List;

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
        return writer.hold(ticketing, memberId, seatIds, now);
    }

    private void requireAdmission(long ticketingId, long memberId, long nowMillis) {
        if (!waitingRoom.isAdmitted(ticketingId, memberId, nowMillis)) {
            throw new BookingException(HttpStatus.FORBIDDEN, "입장 시간이 지났어요. 대기실에서 다시 입장해 주세요.");
        }
    }

    private BookingTicketing openTicketing(long ticketingId, LocalDateTime now) {
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        if (now.isBefore(ticketing.opensAt())) throw new BookingException(HttpStatus.CONFLICT, "아직 예매 오픈 전이에요.");
        if (!now.isBefore(ticketing.closesAt())) throw new BookingException(HttpStatus.CONFLICT, "판매가 종료됐어요.");
        return ticketing;
    }
}
