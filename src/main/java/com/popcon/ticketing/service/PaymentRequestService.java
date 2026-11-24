package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.ReservationStatus;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.ReservationView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * [T-07] 결제 요청. 선점 연장을 커밋한 뒤 결제 서버(내부망)에 승인을 맡긴다.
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

    public PaymentRequestService(ReservationStateService stateService, TicketingBookingMapper mapper,
                                 RestClient paymentRestClient) {
        this.stateService = stateService;
        this.mapper = mapper;
        this.paymentRestClient = paymentRestClient;
    }

    public ReservationStatus requestPayment(long reservationId, long memberId, boolean agreeNoCancel) {
        // 이미 결제가 시작된 주문(버튼 연타)이면 결제 서버를 다시 부르지 않는다
        if (stateService.preparePayment(reservationId, memberId, agreeNoCancel, LocalDateTime.now(Policy.ZONE)) == null) {
            callPaymentServer(reservationId, memberId);
        }
        return status(reservationId, memberId);
    }

    public ReservationStatus status(long reservationId, long memberId) {
        ReservationView view = mapper.findReservationView(reservationId, memberId);
        if (view == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        return new ReservationStatus(view.reservationId(), displayStatus(view), view.status(), view.paymentStatus(),
                view.totalAmount(), view.holdExpiresAt(), LocalDateTime.now(Policy.ZONE));
    }

    private void callPaymentServer(long reservationId, long memberId) {
        try {
            paymentRestClient.post()
                    .uri("/internal/payments")
                    .body(Map.of("orderId", reservationId, "memberId", memberId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            if (code.is4xxClientError()) {
                Map<?, ?> body = e.getResponseBodyAs(Map.class);
                Object message = body == null ? null : body.get("message");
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

    private static String displayStatus(ReservationView view) {
        return switch (view.status()) {
            case "CONFIRMED" -> "CONFIRMED";
            case "EXPIRED" -> "EXPIRED";
            case "CANCELLED" -> "FAILED".equals(view.paymentStatus()) ? "FAILED" : "CANCELLED";
            default -> view.paymentStatus() == null ? "HOLDING"
                    : "FAILED".equals(view.paymentStatus()) ? "FAILED" : "CONFIRMING";
        };
    }
}
