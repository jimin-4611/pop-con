package com.popcon.ticketing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.dto.BookingDtos.ReservationStatus;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.RequestState;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ReservationView;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * [T-07] 결제 요청이 거절됐을 때: 상태 조회는 "확정 대기" 대신 사유와 함께 선점 상태를 보여 주고,
 * 다시 요청하면 거절된 아웃박스 행만 새 본문으로 되돌린다. 거절 결과는 예매를 취소하지 않는다.
 */
class PaymentRequestServiceTest {
    private static final long RESERVATION = 101L;
    private static final long MEMBER = 3L;
    private static final LocalDateTime HOLD_UNTIL = LocalDateTime.of(2026, 12, 5, 10, 8);
    private static final PayRequest PAY = new PayRequest(false, "tgen_pk1", "popcon-R101-20261205100000", 30000);

    private final ObjectMapper json = new ObjectMapper();
    private ReservationStateService stateService;
    private TicketingBookingMapper bookingMapper;
    private PaymentRequestOutboxMapper outbox;
    private PaymentRequestService service;

    @BeforeEach
    void setUp() {
        stateService = mock(ReservationStateService.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        outbox = mock(PaymentRequestOutboxMapper.class);
        service = new PaymentRequestService(stateService, bookingMapper, mock(RestClient.class),
                mock(PaymentServerClient.class), outbox, json);
    }

    private void reservation(String status, String paymentStatus) {
        when(bookingMapper.findReservationView(RESERVATION, MEMBER))
                .thenReturn(new ReservationView(RESERVATION, status, paymentStatus, 30000, HOLD_UNTIL));
    }

    @Test
    void 거절된_요청은_확정_대기가_아니라_선점_상태와_사유를_보여_준다() {
        reservation("PENDING", null);
        when(outbox.findRequest(RESERVATION)).thenReturn(new RequestState("PUBLISHED", "좌석 선점 시간이 지났어요."));

        ReservationStatus status = service.status(RESERVATION, MEMBER);

        assertThat(status.displayStatus()).isEqualTo("HOLDING");
        assertThat(status.paymentError()).isEqualTo("좌석 선점 시간이 지났어요.");
        assertThat(status.holdExpiresAt()).isEqualTo(HOLD_UNTIL);
    }

    @Test
    void 처리_중인_요청은_확정_대기로_보여_준다() {
        reservation("PENDING", null);
        when(outbox.findRequest(RESERVATION)).thenReturn(new RequestState("PUBLISHED", null));

        ReservationStatus status = service.status(RESERVATION, MEMBER);

        assertThat(status.displayStatus()).isEqualTo("CONFIRMING");
        assertThat(status.paymentError()).isNull();
    }

    @Test
    void 결제_요청_전이면_선점_상태이고_사유가_없다() {
        reservation("PENDING", null);

        ReservationStatus status = service.status(RESERVATION, MEMBER);

        assertThat(status.displayStatus()).isEqualTo("HOLDING");
        assertThat(status.paymentError()).isNull();
    }

    @Test
    void 결제_기록이_생기면_거절_표시보다_결제_상태를_따른다() {
        reservation("PENDING", "REQUESTED");

        ReservationStatus status = service.status(RESERVATION, MEMBER);

        assertThat(status.displayStatus()).isEqualTo("CONFIRMING");
        assertThat(status.paymentError()).isNull();
        verify(outbox, never()).findRequest(anyLong());
    }

    @Test
    void 첫_결제_요청은_요청_ID를_붙여_아웃박스에_넣는다() throws Exception {
        reservation("PENDING", null);
        when(outbox.insertRequest(eq(RESERVATION), anyString())).thenReturn(1);

        service.requestPayment(RESERVATION, MEMBER, PAY);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outbox).insertRequest(eq(RESERVATION), payload.capture());
        verify(outbox, never()).resetRejectedRequest(anyLong(), anyString());
        JsonNode body = json.readTree(payload.getValue());
        assertThat(body.get("orderId").asLong()).isEqualTo(RESERVATION);
        assertThat(body.get("paymentKey").asText()).isEqualTo("tgen_pk1");
        assertThat(body.get("requestId").asText()).isNotBlank();
    }

    @Test
    void 다시_요청하면_같은_새_본문으로_거절된_행을_되돌린다() throws Exception {
        reservation("PENDING", null);
        when(outbox.insertRequest(eq(RESERVATION), anyString())).thenReturn(0);
        when(outbox.resetRejectedRequest(eq(RESERVATION), anyString())).thenReturn(1);
        when(outbox.findRequest(RESERVATION)).thenReturn(new RequestState("PENDING", null));

        ReservationStatus status = service.requestPayment(RESERVATION, MEMBER, PAY);

        ArgumentCaptor<String> inserted = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> reset = ArgumentCaptor.forClass(String.class);
        verify(outbox).insertRequest(eq(RESERVATION), inserted.capture());
        verify(outbox).resetRejectedRequest(eq(RESERVATION), reset.capture());
        assertThat(reset.getValue()).isEqualTo(inserted.getValue());
        assertThat(status.displayStatus()).isEqualTo("CONFIRMING");
        assertThat(status.paymentError()).isNull();
    }

    @Test
    void 요청마다_다른_요청_ID를_붙인다() throws Exception {
        reservation("PENDING", null);
        service.requestPayment(RESERVATION, MEMBER, PAY);
        service.requestPayment(RESERVATION, MEMBER, PAY);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(outbox, times(2)).insertRequest(eq(RESERVATION), payload.capture());
        assertThat(json.readTree(payload.getAllValues().get(0)).get("requestId").asText())
                .isNotEqualTo(json.readTree(payload.getAllValues().get(1)).get("requestId").asText());
    }

    @Test
    void 이미_결제가_시작된_주문은_다시_넣지_않는다() {
        reservation("PENDING", "REQUESTED");
        when(stateService.preparePayment(eq(RESERVATION), eq(MEMBER), anyBoolean(), any())).thenReturn("REQUESTED");

        service.requestPayment(RESERVATION, MEMBER, PAY);

        verify(outbox, never()).insertRequest(anyLong(), anyString());
        verify(outbox, never()).resetRejectedRequest(anyLong(), anyString());
    }

    @Test
    void 거절_결과는_요청_ID로_그_요청에만_사유를_남기고_예매를_건드리지_않는다() {
        service.applyRejection(new PaymentResultMessage("RESERVATION", RESERVATION, MEMBER, "REJECTED", 30000, null,
                "결제 정보가 주문과 맞지 않아요.", "req-1"));

        verify(outbox).markRejected(RESERVATION, "req-1", "결제 정보가 주문과 맞지 않아요.");
        verify(stateService, never()).applyPaymentResult(any());
    }

    @Test
    void 사유가_비어_있으면_기본_안내를_남긴다() {
        service.applyRejection(new PaymentResultMessage(null, RESERVATION, MEMBER, "REJECTED", 0, null, " ", null));

        verify(outbox).markRejected(RESERVATION, null, PaymentRequestService.DEFAULT_REJECT_REASON);
    }

    @Test
    void 예매가_아닌_주문의_거절은_무시한다() {
        service.applyRejection(new PaymentResultMessage("TRANSFER", 5, MEMBER, "REJECTED", 0, null, "x", "req-1"));

        verify(outbox, never()).markRejected(anyLong(), any(), any());
    }
}
