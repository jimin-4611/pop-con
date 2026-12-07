package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.AfterSaleDtos.CheckinResult;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketMapper.CheckedTicket;
import com.popcon.ticketing.mapper.TicketMapper.CheckinEvent;
import com.popcon.ticketing.mapper.TicketMapper.TicketRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-16] 검표: 다른 행사 티켓이나 서명이 틀린 QR(지어낸 QR, 지난 캡처)로는 좌석·예매자·입장 시각을 알 수 없다.
 * 방금 입장한 티켓을 다시 찍은 경우(서명 유효)에는 이미 입장했다는 안내와 함께 정보를 보여 준다.
 */
class TicketCheckServiceTest {
    private static final long TICKETING = 10L;
    private static final long EVENT = 100L;
    private static final long OTHER_EVENT = 200L;
    private static final long PARTNER = 5L;
    private static final long TICKET = 77L;
    private static final String SECRET = "00112233445566778899aabbccddeeff";

    private TicketMapper mapper;
    private TicketCheckService service;

    @BeforeEach
    void setUp() {
        mapper = mock(TicketMapper.class);
        service = new TicketCheckService(mapper);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findCheckinEvent(TICKETING)).thenReturn(new CheckinEvent(TICKETING, EVENT, "팝콘 콘서트", PARTNER,
                now.plusMinutes(30), now.plusHours(3), 40, 12));
    }

    private static TicketRow ticket(long eventId, String status) {
        return new TicketRow(TICKET, 1L, 9L, eventId, 3L, status, SECRET, false);
    }

    private static CheckedTicket checked(String status, LocalDateTime usedAt) {
        return new CheckedTicket(TICKET, EVENT, status, "A구역 1열 3번", "팝콘러버", usedAt);
    }

    private static String validPayload() {
        return TicketQrCodec.payload(TICKET, SECRET, System.currentTimeMillis());
    }

    /** 티켓 번호만 맞고 코드는 지어낸 QR */
    private static String forgedPayload() {
        return "PC1." + TICKET + ".AAAAAAAAAAAA";
    }

    private static void assertNoTicketDetails(CheckinResult result) {
        assertThat(result.ok()).isFalse();
        assertThat(result.ticketId()).isNull();
        assertThat(result.seatName()).isNull();
        assertThat(result.holderNickname()).isNull();
        assertThat(result.usedAt()).isNull();
    }

    @Test
    void 서명이_맞는_사용_가능_티켓은_입장_처리한다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "ISSUED"));
        when(mapper.findChecked(TICKET)).thenReturn(checked("ISSUED", null),
                checked("USED", LocalDateTime.now(Policy.ZONE)));
        when(mapper.markUsed(anyLong(), anyLong(), anyLong(), any())).thenReturn(1);

        CheckinResult result = service.checkin(TICKETING, PARTNER, validPayload());

        assertThat(result.ok()).isTrue();
        assertThat(result.seatName()).isEqualTo("A구역 1열 3번");
        assertThat(result.holderNickname()).isEqualTo("팝콘러버");
        verify(mapper).markUsed(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void 다른_행사_티켓은_서명이_맞아도_예매_정보를_주지_않는다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(OTHER_EVENT, "USED"));

        CheckinResult result = service.checkin(TICKETING, PARTNER, validPayload());

        assertNoTicketDetails(result);
        assertThat(result.reason()).isEqualTo("다른 행사의 티켓이에요.");
        verify(mapper, never()).findChecked(anyLong());
        verify(mapper, never()).markUsed(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void 지어낸_QR로는_사용_가능_티켓의_예매_정보를_알_수_없다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "ISSUED"));

        CheckinResult result = service.checkin(TICKETING, PARTNER, forgedPayload());

        assertNoTicketDetails(result);
        assertThat(result.reason()).startsWith("만료된 QR이에요.");
        verify(mapper, never()).findChecked(anyLong());
        verify(mapper, never()).markUsed(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void 지어낸_QR로는_이미_입장한_티켓의_좌석과_입장_시각을_알_수_없다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "USED"));

        CheckinResult result = service.checkin(TICKETING, PARTNER, forgedPayload());

        assertNoTicketDetails(result);
        // BBC-6: 서명을 먼저 본다. 지어낸 QR로는 이미 입장했는지도 알 수 없다
        assertThat(result.reason()).startsWith("만료된 QR이에요.");
        verify(mapper, never()).findChecked(anyLong());
    }

    @Test
    void 지어낸_QR로는_취소_여부나_다른_행사인지도_알_수_없다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "VOID"));
        CheckinResult voided = service.checkin(TICKETING, PARTNER, forgedPayload());
        when(mapper.findTicket(TICKET)).thenReturn(ticket(OTHER_EVENT, "ISSUED"));
        CheckinResult other = service.checkin(TICKETING, PARTNER, forgedPayload());
        when(mapper.findTicket(TICKET)).thenReturn(null);
        CheckinResult missing = service.checkin(TICKETING, PARTNER, forgedPayload());

        assertNoTicketDetails(voided);
        assertThat(voided.reason()).startsWith("만료된 QR이에요.");
        assertThat(other.reason()).isEqualTo(voided.reason());
        assertThat(missing.reason()).isEqualTo(voided.reason());
    }

    @Test
    void 지난_구간의_캡처_QR도_예매_정보를_주지_않는다() {
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "ISSUED"));
        long threeWindowsAgo = System.currentTimeMillis() - 3 * Policy.QR_WINDOW_SECONDS * 1000L;

        CheckinResult result = service.checkin(TICKETING, PARTNER, TicketQrCodec.payload(TICKET, SECRET, threeWindowsAgo));

        assertNoTicketDetails(result);
        verify(mapper, never()).findChecked(anyLong());
    }

    @Test
    void 방금_입장한_티켓을_다시_찍으면_이미_입장했다고_좌석과_시각을_보여_준다() {
        LocalDateTime usedAt = LocalDateTime.now(Policy.ZONE).minusSeconds(5);
        when(mapper.findTicket(TICKET)).thenReturn(ticket(EVENT, "USED"));
        when(mapper.findChecked(TICKET)).thenReturn(checked("USED", usedAt));

        CheckinResult result = service.checkin(TICKETING, PARTNER, validPayload());

        assertThat(result.ok()).isFalse();
        assertThat(result.reason()).startsWith("이미 입장한 티켓이에요. (");
        assertThat(result.seatName()).isEqualTo("A구역 1열 3번");
        assertThat(result.holderNickname()).isEqualTo("팝콘러버");
        assertThat(result.usedAt()).isEqualTo(usedAt);
        verify(mapper, never()).markUsed(anyLong(), anyLong(), anyLong(), any());
    }

    @Test
    void 형식이_틀리거나_없는_티켓은_정보_없이_거부한다() {
        assertNoTicketDetails(service.checkin(TICKETING, PARTNER, "hello"));

        when(mapper.findTicket(TICKET)).thenReturn(null);
        assertNoTicketDetails(service.checkin(TICKETING, PARTNER, forgedPayload()));
    }
}
