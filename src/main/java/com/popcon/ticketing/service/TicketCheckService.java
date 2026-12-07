package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinResult;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinSummary;
import com.popcon.ticketing.dto.AfterSaleDtos.TicketQr;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.CheckedTicket;
import com.popcon.ticketing.mapper.TicketMapper.CheckinEvent;
import com.popcon.ticketing.mapper.TicketMapper.TicketRow;
import com.popcon.ticketing.mapper.TicketMapper.TicketView;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * [T-16] 회전 QR 티켓 표시와 검표.
 * - QR 코드는 서버가 계산해서 내려준다 (비밀키는 화면에 보내지 않는다)
 * - 검표는 그 행사를 등록한 관계자만, 공연 시작 2시간 전부터 종료 시각까지
 * - 입장 처리는 조건부 UPDATE라 같은 티켓이 동시에 두 번 찍혀도 한 번만 성공한다
 * - QR 서명을 먼저 확인한다. 서명이 틀리면 티켓 상태(입장 여부·취소·양도)와 행사를 알려 주지 않는다.
 *   거부할 때 좌석·예매자 닉네임·입장 시각은 QR 서명이 맞는 자기 행사 티켓일 때만 보여 준다.
 *   티켓 번호만 넣어 지어낸 QR이나 지난 캡처로 다른 사람의 예매 정보를 알아낼 수 없게 한다
 */
@Service
@Profile("cluster")
public class TicketCheckService {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final TicketMapper ticketMapper;

    public TicketCheckService(TicketMapper ticketMapper) {
        this.ticketMapper = ticketMapper;
    }

    /** 정지 계정도 이미 산 티켓은 볼 수 있다 (설계서 M-02) */
    public TicketQr qr(long ticketId, long memberId) {
        TicketView view = ticketMapper.findView(ticketId);
        if (view == null || view.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓을 찾을 수 없어요.");
        }
        long now = System.currentTimeMillis();
        String payload = null;
        if ("ISSUED".equals(view.status())) {
            TicketRow ticket = ticketMapper.findTicket(ticketId);
            payload = TicketQrCodec.payload(ticketId, ticket.qrSecret(), now);
        }
        return new TicketQr(ticketId, view.status(), view.eventTitle(), view.venue(), view.seatName(),
                view.showStartsAt(), view.usedAt(), payload, TicketQrCodec.windowEndsAt(now), now, view.roundNo());
    }

    public CheckinSummary summary(long ticketingId, long partnerId) {
        CheckinEvent event = ownedEvent(ticketingId, partnerId);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        LocalDateTime opensAt = opensAt(event);
        return new CheckinSummary(ticketingId, event.title(), event.showStartsAt(), event.showEndsAt(), opensAt,
                !now.isBefore(opensAt) && now.isBefore(event.showEndsAt()), event.issued(), event.used());
    }

    public CheckinResult checkin(long ticketingId, long partnerId, String payload) {
        CheckinEvent event = ownedEvent(ticketingId, partnerId);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        if (now.isBefore(opensAt(event)) || !now.isBefore(event.showEndsAt())) {
            throw new BookingException(HttpStatus.CONFLICT, "검표 가능 시간이 아니에요. 공연 시작 "
                    + Policy.CHECKIN_OPEN_BEFORE_HOURS + "시간 전부터 종료 시각까지 검표할 수 있어요.");
        }
        TicketQrCodec.Parsed parsed = TicketQrCodec.parse(payload);
        if (parsed == null) return reject(event, null, "팝콘 티켓 QR이 아니에요.");
        TicketRow ticket = ticketMapper.findTicket(parsed.ticketId());
        // 서명(현재·직전 30초 구간)부터 확인한다. 서명이 틀리면(지어낸 QR, 지난 캡처) 티켓이 있는지·어느 행사인지·
        // 이미 입장했는지 같은 상태를 하나도 알려 주지 않고 같은 사유로 거부한다
        boolean signed = ticket != null && ticket.qrSecret() != null
                && TicketQrCodec.matches(parsed, ticket.qrSecret(), System.currentTimeMillis());
        if (!signed) {
            return reject(event, null, "만료된 QR이에요. 화면 캡처일 수 있어요. 티켓 화면을 다시 열어 달라고 해 주세요.");
        }
        // 다른 행사의 티켓은 좌석·예매자 정보를 주지 않는다 (자기 행사 것만 검표한다)
        if (ticket.eventId() != event.eventId()) return reject(event, null, "다른 행사의 티켓이에요.");
        // 방금 입장한 티켓을 다시 찍은 경우(서명 유효)는 좌석·입장 시각까지 보여 준다
        CheckedTicket info = ticketMapper.findChecked(ticket.ticketId());
        String refused = refusal(ticket.status(), info);
        if (refused != null) return reject(event, info, refused);
        if (ticketMapper.markUsed(ticket.ticketId(), event.eventId(), partnerId, now) == 0) {
            // 같은 순간 다른 검표기에서 먼저 처리됨
            CheckedTicket latest = ticketMapper.findChecked(ticket.ticketId());
            String reason = refusal(latest.status(), latest);
            return reject(event, latest, reason == null ? "입장 처리하지 못했어요. 다시 찍어 주세요." : reason);
        }
        CheckedTicket used = ticketMapper.findChecked(ticket.ticketId());
        CheckinEvent counts = ticketMapper.findCheckinEvent(ticketingId);
        return new CheckinResult(true, null, used.ticketId(), used.seatName(), used.holderNickname(), used.usedAt(),
                counts.issued(), counts.used());
    }

    private static String refusal(String status, CheckedTicket info) {
        return switch (status) {
            case "USED" -> "이미 입장한 티켓이에요." + (info != null && info.usedAt() != null
                    ? " (" + TIME.format(info.usedAt()) + " 입장)" : "");
            case "VOID" -> "취소되었거나 양도된 티켓이에요.";
            case "TRANSFERRING" -> "양도 진행 중인 티켓이라 입장할 수 없어요.";
            default -> null;
        };
    }

    private CheckinResult reject(CheckinEvent event, CheckedTicket info, String reason) {
        return new CheckinResult(false, reason, info == null ? null : info.ticketId(),
                info == null ? null : info.seatName(), info == null ? null : info.holderNickname(),
                info == null ? null : info.usedAt(), event.issued(), event.used());
    }

    private CheckinEvent ownedEvent(long ticketingId, long partnerId) {
        CheckinEvent event = ticketMapper.findCheckinEvent(ticketingId);
        if (event == null) throw new BookingException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        if (event.ownerMemberId() == null || event.ownerMemberId() != partnerId) {
            throw new BookingException(HttpStatus.FORBIDDEN, "자기 행사만 검표할 수 있어요.");
        }
        return event;
    }

    private static LocalDateTime opensAt(CheckinEvent event) {
        return event.showStartsAt().minusHours(Policy.CHECKIN_OPEN_BEFORE_HOURS);
    }
}
