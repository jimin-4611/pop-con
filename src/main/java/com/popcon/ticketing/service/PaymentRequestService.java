package com.popcon.ticketing.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.dto.BookingDtos.ReservationStatus;
import com.popcon.ticketing.mapper.PaymentRequestOutboxMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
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

/**
 * [T-07] 결제 준비와 결제 요청. 선점 연장을 커밋한 뒤 결제 요청을 MySQL Outbox(PAYMENT_REQUEST)에 기록하고,
 * RabbitMQ를 통해 결제 서버에 비동기 전달한다. Payment·RabbitMQ 일시 장애에도 요청이 유실되지 않는다.
 * 토스: 결제 준비(checkout) → 화면이 토스 결제창을 연다 → 인증 결과(paymentKey)로 결제 요청.
 * 모의 PG: 결제 준비 직후 화면이 paymentKey 없이 바로 결제 요청.
 * 결제 서버가 orderId로 금액을 다시 계산하므로 화면에서 온 금액은 쓰지 않는다.
 * 확정은 RabbitMQ 메시지로 따로 오므로, 승인이 끝나도 화면은 예매 상태를 조회해 "확정 대기"를 보여준다.
 */
@Service
@Profile("cluster")
public class PaymentRequestService {
    private static final Logger log = LoggerFactory.getLogger(PaymentRequestService.class);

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
            enqueuePaymentRequest(reservationId, memberId, request);
        }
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
        try {
            requestOutboxMapper.insertRequest(reservationId, objectMapper.writeValueAsString(body));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("결제 요청 직렬화 실패", e);
        }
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
        boolean requestQueued = view.paymentStatus() == null && "PENDING".equals(view.status())
                && requestOutboxMapper.existsRequest(reservationId) > 0;
        return new ReservationStatus(view.reservationId(), displayStatus(view, requestQueued), view.status(), view.paymentStatus(),
                view.totalAmount(), view.holdExpiresAt(), LocalDateTime.now(Policy.ZONE));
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
