package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.BookingDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentCheckout;
import com.popcon.ticketing.mapper.TicketTransferMapper.TransferView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * [T-21] 양도 수락(결제). 수락 상태를 커밋한 뒤 결제 서버에 양도 결제를 맡긴다.
 * 토스: 결제 준비(checkout, PAYING으로 바꿈) → 화면이 결제창을 연다 → 인증 결과로 수락(accept).
 * 결제창을 닫고 떠나면 결제 기록이 없는 PAYING이 남는데, 결제 제한 시간이 지나면 만료 스케줄러가 수락 대기로 되돌린다.
 * 성사(소유자 변경·새 티켓·양도인 환불)는 RabbitMQ 결제 결과 메시지로 따로 온다.
 * 기한이 지난 양도는 스케줄러가 정리한다.
 */
@Service
@Profile("cluster")
public class TransferPaymentService {
    private static final Logger log = LoggerFactory.getLogger(TransferPaymentService.class);

    private final TicketTransferService transferService;
    private final RestClient paymentRestClient;
    private final PaymentServerClient paymentServer;

    public TransferPaymentService(TicketTransferService transferService, RestClient paymentRestClient,
                                  PaymentServerClient paymentServer) {
        this.transferService = transferService;
        this.paymentRestClient = paymentRestClient;
        this.paymentServer = paymentServer;
    }

    public PaymentCheckout checkout(long recipientId, long transferId) {
        transferService.prepareAccept(recipientId, transferId);
        try {
            return paymentServer.checkout("TRANSFER", transferId, recipientId);
        } catch (BookingException e) {
            transferService.revertAccept(transferId);
            throw e;
        }
    }

    public TransferView accept(long recipientId, long transferId, PayRequest request) {
        if (transferService.prepareAccept(recipientId, transferId)) {
            call(recipientId, transferId, request);
        }
        return transferService.view(recipientId, transferId);
    }

    private void call(long recipientId, long transferId, PayRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("transferId", transferId);
        body.put("memberId", recipientId);
        body.put("paymentKey", request.paymentKey());
        body.put("orderKey", request.orderKey());
        body.put("amount", request.amount());
        try {
            paymentRestClient.post()
                    .uri("/internal/payments/transfer")
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException e) {
            HttpStatusCode code = e.getStatusCode();
            log.warn("[T-21] 양도 결제 요청 실패 transferId={} status={}", transferId, code);
            transferService.revertAccept(transferId);
            if (code.is4xxClientError()) {
                Map<?, ?> error = e.getResponseBodyAs(Map.class);
                Object message = error == null ? null : error.get("message");
                throw new BookingException(HttpStatus.valueOf(code.value()),
                        message == null ? "결제를 시작할 수 없어요." : message.toString());
            }
            throw new BookingException(HttpStatus.SERVICE_UNAVAILABLE, "결제 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
        } catch (ResourceAccessException e) {
            // 응답 시간 초과면 결제 서버가 이미 승인을 진행 중일 수 있다 → 결제 기록이 없을 때만 되돌린다
            log.warn("[T-21] 결제 서버 응답 없음 transferId={} : {}", transferId, e.getMessage());
            transferService.revertAccept(transferId);
        }
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 15_000)
    public void expireTransfers() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        int closed = 0;
        for (long transferId : transferService.findExpired(now)) {
            try {
                if (transferService.expire(transferId, now)) closed++;
            } catch (RuntimeException e) {
                log.warn("[T-21] 양도 만료 처리 실패 transferId={}", transferId, e);
            }
        }
        if (closed > 0) log.info("[T-21] 기한 지난 양도 정리 {}건", closed);
    }
}
