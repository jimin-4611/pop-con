package com.popcon.ticketing.service;

import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.IssueTarget;
import com.popcon.ticketing.mapper.TicketMapper.NewTicket;
import com.popcon.ticketing.mapper.TicketMapper.NewTicketHolder;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.List;

/**
 * [T-08][T-16] 예매 확정 시 좌석마다 티켓과 QR 비밀키를 만든다. 호출하는 쪽 트랜잭션 안에서 부른다.
 * 이미 티켓이 있는 좌석은 건너뛰므로 같은 확정이 두 번 와도 한 장만 생긴다 (uk_ticket_item).
 */
@Component
@Profile("cluster")
public class TicketIssuer {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TicketMapper ticketMapper;

    public TicketIssuer(TicketMapper ticketMapper) {
        this.ticketMapper = ticketMapper;
    }

    public void issueForReservation(long reservationId) {
        List<IssueTarget> targets = ticketMapper.findIssueTargets(reservationId);
        if (targets.isEmpty()) return;
        ticketMapper.insertTickets(targets.stream()
                .map(t -> new NewTicket(t.reservationItemId(), t.memberId(), t.eventId(), t.seatId(), newSecret(), false))
                .toList());
    }

    /** [T-21] 양도 성사로 받는 사람에게 새 티켓 (기존 QR은 무효가 된다) */
    public long issueTransferred(long reservationItemId, long memberId, long eventId, long seatId) {
        var holder = new NewTicketHolder(new NewTicket(reservationItemId, memberId, eventId, seatId, newSecret(), true));
        ticketMapper.insertTicket(holder);
        return holder.ticketId;
    }

    private static String newSecret() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
