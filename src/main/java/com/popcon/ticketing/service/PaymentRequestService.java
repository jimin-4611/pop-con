package com.popcon.ticketing.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.MyHold;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.dto.BookingDtos.ReservationStatus;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper.RequestState;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ActiveHold;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ReservationView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * [T-07] 결제 준비와 결제 요청. 선점 연장을 커밋한 뒤 결제 요청을 MySQL Outbox(PAYMENT_REQUEST)에 기록하고,
 * RabbitMQ를 통해 결제 서버에 비동기 전달한다. Payment·RabbitMQ 일시 장애에도 요청이 유실되지 않는다.
 * 토스: 결제 준비(checkout) → 화면이 토스 결제창을 연다 → 인증 결과(paymentKey)로 결제 요청.
 * 모의 PG: 결제 준비 직후 화면이 paymentKey 없이 바로 결제 요청.
 * 결제 서버가 orderId로 금액을 다시 계산하므로 화면에서 온 금액은 쓰지 않는다.
 * 확정은 RabbitMQ 메시지로 따로 오므로, 승인이 끝나도 화면은 예매 상태를 조회해 "확정 대기"를 보여준다.
 * 결제 서버가 결제를 시작하지 못한 요청은 REJECTED 결과로 돌아온다 → 예매는 그대로 두고 사유를 보여 주며,
 * 선점 시간 안에 다시 요청하면 같은 아웃박스 행을 새 본문으로 다시 발행한다.
 */
@Service
@Profile("cluster")
public class PaymentRequestService {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestService.class);
    static final String DEFAULT_REJECT_REASON = "결제를 시작하지 못했어요. 다시 결제해 주세요.";
    /** payment.pg_tid가 VARCHAR(64)라 결제 서버가 더 긴 결제 키를 거절한다 (PaymentService.pay와 같은 값) */
    static final int MAX_PAYMENT_KEY_LENGTH = 64;

    private final ReservationStateService stateService;
    private final TicketingBookingMapper mapper;
    private final RestClient paymentRestClient;
    private final PaymentServerClient paymentServer;
    private final PaymentRequestOutboxMapper requestOutboxMapper;
    private final ObjectMapper objectMapper;

    @Value("${popcon.payment.allow-skip:false}")
    private boolean paymentSkipAllowed;

    public PaymentRequestService(ReservationStateService stateService, TicketingBookingMapper mapper,
                                 RestClient paymentRestClient, PaymentServerClient paymentServer,
                                 PaymentRequestOutboxMapper requestOutboxMapper, ObjectMapper objectMapper) {
        this.stateService = stateService;
        this.mapper = mapper;
        this.paymentRestClient = paymentRestClient;
        this.paymentServer = paymentServer;
        this.requestOutboxMapper = requestOutboxMapper;
        this.objectMapper = objectMapper;
    }

    /** 결제창을 열기 전. 선점을 결제 제한 시간만큼 연장하고 결제 서버에서 주문 키·금액을 받는다 */
    public PaymentCheckout checkout(long reservationId, long memberId, boolean agreeNoCancel) {
        stateService.preparePayment(reservationId, memberId, agreeNoCancel, LocalDateTime.now(Policy.ZONE));
        return paymentServer.checkout("RESERVATION", reservationId, memberId);
    }

    public ReservationStatus requestPayment(long reservationId, long memberId, PayRequest request) {
        // 이미 결제가 시작된 주문(버튼 연타, 결제창 결과 페이지 새로고침)이면 중복 등록하지 않는다
        if (stateService.preparePayment(reservationId, memberId, request.agreeNoCancel(), LocalDateTime.now(Policy.ZONE)) == null) {
            validateBeforeQueue(request);
            enqueuePaymentRequest(reservationId, memberId, request);
        }
        return status(reservationId, memberId);
    }

    /**
     * [T-07] 결제 서버가 큐에서 꺼내 바로 거절할 요청은 큐에 넣기 전에 400으로 돌려보낸다 (감사 PAY-13 권고).
     * 토스는 결제창 인증 결과(paymentKey·orderKey)가 있어야 하고, 결제 키는 저장할 수 있는 길이여야 한다.
     * 금액·주문 키가 주문과 맞는지는 결제 서버가 DB로 다시 확인한다
     */
    private void validateBeforeQueue(PayRequest request) {
        boolean noKey = request.paymentKey() == null || request.paymentKey().isBlank();
        if (paymentServer.requiresPaymentKey()
                && (noKey || request.orderKey() == null || request.orderKey().isBlank())) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "결제창에서 결제를 마친 뒤 승인할 수 있어요.");
        }
        if (!noKey && request.paymentKey().length() > MAX_PAYMENT_KEY_LENGTH) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "결제 키 형식이 올바르지 않아요.");
        }
    }

    /**
     * [T-06][T-07] 이 회차에서 내가 직접 선점한 결제 전·결제 중 예매. 없으면 null.
     * 결제 전 선점은 아직 내 HOLD 좌석이 남아 있고 만료 전일 때만 돌려준다 (만료된 것은 정리 스케줄러가 곧 반환한다)
     */
    public MyHold myHold(long ticketingId, long memberId) {
        BookingTicketing ticketing = mapper.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        ActiveHold hold = mapper.findMyActiveHold(memberId, ticketing.eventId());
        if (hold == null) return null;
        ReservationStatus status = status(hold.reservationId(), memberId);
        LocalDateTime now = status.serverNow();
        boolean holding = "HOLDING".equals(status.displayStatus());
        if (holding && (hold.holdExpiresAt() == null || !hold.holdExpiresAt().isAfter(now))) return null;
        if (!holding && !"CONFIRMING".equals(status.displayStatus())) return null;
        return new MyHold(hold.reservationId(), hold.totalAmount(), hold.holdExpiresAt(), now,
                mapper.findItemSeatIds(hold.reservationId(), "PENDING"),
                ticketing.showStartsAt().minusHours(Policy.CANCEL_DEADLINE_HOURS), paymentSkipAllowed,
                status.displayStatus(), status.paymentError());
    }

    /**
     * [T-06] 선점 포기 (공통 규칙 2). 결제 요청이 큐에 있거나 처리 중이면 포기하지 않는다 (승인 뒤 환불로 이어지지 않게).
     * 거절된 결제 요청만 남은 예매는 포기할 수 있다
     */
    public ReservationStatus releaseHold(long reservationId, long memberId) {
        if (mapper.findReservationView(reservationId, memberId) == null) {
            throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        }
        RequestState request = requestOutboxMapper.findRequest(reservationId);
        if (request != null && !request.rejected()) {
            throw new BookingException(HttpStatus.CONFLICT, "결제가 진행 중이라 선점을 포기할 수 없어요. 결과를 기다려 주세요.");
        }
        stateService.releaseHold(reservationId, memberId);
        return status(reservationId, memberId);
    }

    private void enqueuePaymentRequest(long reservationId, long memberId, PayRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderType", "RESERVATION");
        body.put("orderId", reservationId);
        body.put("memberId", memberId);
        body.put("paymentKey", request.paymentKey());
        body.put("orderKey", request.orderKey());
        body.put("amount", request.amount());
        // 결제 서버가 거절 결과에 그대로 돌려준다 → 다시 요청한 뒤 늦게 온 이전 거절이 새 요청에 붙지 않는다
        body.put("requestId", UUID.randomUUID().toString());
        String payload;
        try {
            payload = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("결제 요청 직렬화 실패", e);
        }
        // 이미 행이 있으면(다시 요청) 거절된 요청일 때만 되돌린다. 처리 중인 요청은 그대로 두어 결과를 기다린다
        if (requestOutboxMapper.insertRequest(reservationId, payload) == 0
                && requestOutboxMapper.resetRejectedRequest(reservationId, payload) > 0) {
            log.info("[T-07] 거절된 결제 요청을 다시 발행 대기로 돌림 orderId={}", reservationId);
        }
    }

    /**
     * [T-07] 결제 서버가 결제를 시작하지 못한 요청(REJECTED). 결제 기록이 없으므로 예매·선점은 그대로 두고
     * 요청 행에 사유만 남긴다 → 상태 조회가 "확정 대기" 대신 사유를 보여 주고, 다시 요청할 수 있다.
     * 같은 메시지를 다시 받아도 같은 사유를 다시 쓸 뿐이다.
     */
    public void applyRejection(PaymentResultMessage message) {
        if (message.type() != null && !"RESERVATION".equals(message.type())) {
            // 결제 요청 큐는 예매만 쓴다. 다른 주문의 거절은 그 주문을 실패로 닫지 않게 여기서 멈춘다
            log.warn("[T-07] 예매가 아닌 주문의 결제 요청 거절은 무시 type={} orderId={}", message.type(), message.orderId());
            return;
        }
        String reason = message.reason() == null || message.reason().isBlank() ? DEFAULT_REJECT_REASON : message.reason();
        int marked = requestOutboxMapper.markRejected(message.orderId(), message.requestId(), reason);
        log.info("[T-07] 결제 요청 거절 orderId={} marked={} reason={}", message.orderId(), marked, reason);
    }

    /**
     * [T-07] 테스트 환경 전용 결제 건너뛰기. 결제 서버가 PG 없이 승인으로 기록하고, 확정은 일반 결제처럼 메시지로 온다.
     * 메인 앱과 결제 서버 양쪽에서 popcon.payment.allow-skip을 확인한다.
     */
    public ReservationStatus skipPayment(long reservationId, long memberId, boolean agreeNoCancel) {
        if (!paymentSkipAllowed) {
            throw new BookingException(HttpStatus.FORBIDDEN, "이 환경에서는 결제를 건너뛸 수 없어요.");
        }
        if (stateService.preparePayment(reservationId, memberId, agreeNoCancel, LocalDateTime.now(Policy.ZONE)) == null) {
            callPaymentServer("/internal/payments/skip", reservationId, memberId, new PayRequest(agreeNoCancel, null, null, null));
        }
        return status(reservationId, memberId);
    }

    public ReservationStatus status(long reservationId, long memberId) {
        ReservationView view = mapper.findReservationView(reservationId, memberId);
        if (view == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        RequestState request = view.paymentStatus() == null && "PENDING".equals(view.status())
                ? requestOutboxMapper.findRequest(reservationId) : null;
        boolean requestQueued = request != null && !request.rejected();
        String paymentError = request != null && request.rejected() ? request.rejectReason() : null;
        return new ReservationStatus(view.reservationId(), displayStatus(view, requestQueued), view.status(), view.paymentStatus(),
                view.totalAmount(), view.holdExpiresAt(), LocalDateTime.now(Policy.ZONE), paymentError);
    }

    private void callPaymentServer(String uri, long reservationId, long memberId, PayRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", reservationId);
        body.put("memberId", memberId);
        body.put("paymentKey", request.paymentKey());
        body.put("orderKey", request.orderKey());
        body.put("amount", request.amount());
        try {
            paymentRestClient.post()
                    .uri(uri)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.is4xxClientError()) {
                Map<?, ?> error = e.getResponseBodyAs(Map.class);
                Object message = error == null ? null : error.get("message");
                throw new BookingException(HttpStatus.valueOf(code.value()),
                        message == null ? "결제를 시작할 수 없어요." : message.toString());
            }
            log.warn("[T-07] 결제 서버 오류 orderId={} status={}", reservationId, code);
            failIfNotStarted(reservationId);
        } catch (ResourceAccessException e) {
            // 응답 시간 초과면 결제 서버가 이미 승인을 진행 중일 수 있다 → 상태 조회로 이어간다
            log.warn("[T-07] 결제 서버 응답 없음 orderId={} : {}", reservationId, e.getMessage());
            failIfNotStarted(reservationId);
        }
    }

    private void failIfNotStarted(long reservationId) {
        if (mapper.findPaymentStatus(reservationId) == null) {
            throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "결제 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
        }
    }

    private static String displayStatus(ReservationView view, boolean requestQueued) {
        return switch (view.status()) {
            case "CONFIRMED" -> "CONFIRMED";
            case "EXPIRED" -> "EXPIRED";
            case "CANCELLED" -> "FAILED".equals(view.paymentStatus()) ? "FAILED" : "CANCELLED";
            default -> {
                if (view.paymentStatus() != null) {
                    yield "FAILED".equals(view.paymentStatus()) ? "FAILED" : "CONFIRMING";
                }
                yield requestQueued ? "CONFIRMING" : "HOLDING";
            }
        };
    }
}
