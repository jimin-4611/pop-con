package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [T-08] 예매 상태 변경 (확정, 결제 실패 반환, 선점 만료 반환).
 * 잠금 순서: 예매 행 → 좌석(seat_id 오름차순). 같은 메시지가 다시 와도 상태를 보고 한 번만 바꾼다.
 */
@Service
@Profile("cluster")
public class ReservationStateService {
    private static final Logger log = LoggerFactory.getLogger(ReservationStateService.class);

    private final TicketingBookingMapper mapper;
    private final BookingGuardRepository guard;
    private final SeatReturnService seatReturn;
    private final TicketIssuer ticketIssuer;
    /** [T-20] 확정·반환 뒤 그룹 예매 등이 이어서 상태를 바꾼다 */
    private final ObjectProvider<ReservationOutcomeListener> outcomeListeners;
    /** [W][L] 확정 후처리 (구매권·당첨 좌석 결제 완료, 직접 예매 시 대기 자동 취소) */
    private final ObjectProvider<TicketingSaleHook> saleHooks;
    /** [N-03] 예매 확정 알림 */
    private final ActivityNotifier notifier;

    public ReservationStateService(TicketingBookingMapper mapper, BookingGuardRepository guard,
                                   SeatReturnService seatReturn, TicketIssuer ticketIssuer,
                                   ObjectProvider<ReservationOutcomeListener> outcomeListeners,
                                   ObjectProvider<TicketingSaleHook> saleHooks,
                                   ActivityNotifier notifier) {
        this.mapper = mapper;
        this.guard = guard;
        this.seatReturn = seatReturn;
        this.ticketIssuer = ticketIssuer;
        this.outcomeListeners = outcomeListeners;
        this.saleHooks = saleHooks;
        this.notifier = notifier;
    }

    /**
     * [T-07] 결제 시작 준비. 처음 한 번만 선점을 결제 제한 시간만큼 연장한다.
     * @return 이미 결제가 시작된 주문이면 그 결제 상태, 처음이면 null
     */
    @Transactional
    public String preparePayment(long reservationId, long memberId, boolean agreeNoCancel, LocalDateTime now) {
        LockedReservation reservation = mapper.lockReservation(reservationId);
        if (reservation == null || reservation.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        }
        String paymentStatus = mapper.findPaymentStatus(reservationId);
        if (paymentStatus != null) return paymentStatus;
        // [T-10] 취소 기한이 지난 뒤의 예매는 취소할 수 없다는 데 동의해야 결제한다
        LocalDateTime cancelDeadline = mapper.findShowStartsAtByEvent(reservation.eventId())
                .minusHours(Policy.CANCEL_DEADLINE_HOURS);
        if (!now.isBefore(cancelDeadline) && !agreeNoCancel) {
            throw new BookingException(HttpStatus.CONFLICT, "공연 시작 " + Policy.CANCEL_DEADLINE_HOURS
                    + "시간 전부터는 예매를 취소할 수 없어요. 동의한 뒤 결제해 주세요.");
        }
        if (!"PENDING".equals(reservation.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "결제할 수 없는 예매예요. (" + reservation.status() + ")");
        }
        List<Long> seatIds = mapper.findItemSeatIds(reservationId, "PENDING");
        boolean holding = mapper.lockSeatsByIds(seatIds).stream().allMatch(seat ->
                "HOLD".equals(seat.status()) && Long.valueOf(memberId).equals(seat.holdMemberId())
                        && seat.holdExpiresAt() != null && seat.holdExpiresAt().isAfter(now));
        if (!holding) {
            throw new BookingException(HttpStatus.CONFLICT, "좌석 선점 시간이 지났어요. 좌석을 다시 선택해 주세요.");
        }
        if (guard.markPaymentExtension(reservationId)) {
            mapper.extendHolds(seatIds, memberId, now, now.plusMinutes(Policy.PAYMENT_LIMIT_MINUTES));
        }
        return null;
    }

    /** RabbitMQ 결제 결과 반영. 이 메서드가 커밋된 뒤 리스너가 끝나고 ACK가 나간다 */
    @Transactional
    public void applyPaymentResult(PaymentResultMessage message) {
        LockedReservation reservation = mapper.lockReservation(message.orderId());
        if (reservation == null) {
            log.error("[T-08] 결제 결과의 예매가 없음 orderId={}", message.orderId());
            return;
        }
        if ("APPROVED".equals(message.result())) {
            confirm(reservation);
        } else {
            release(reservation, "CANCELLED");
        }
    }

    private void confirm(LockedReservation reservation) {
        switch (reservation.status()) {
            case "CONFIRMED" -> log.info("[T-08] 이미 확정된 주문, 중복 메시지 무시 orderId={}", reservation.reservationId());
            case "PENDING" -> {
                List<Long> seatIds = mapper.findItemSeatIds(reservation.reservationId(), "PENDING");
                mapper.lockSeatsByIds(seatIds);
                int booked = mapper.bookSeats(seatIds, reservation.memberId());
                if (booked != seatIds.size()) {
                    // 결제 진행 중에는 만료 정리를 하지 않으므로 여기 오면 데이터 불일치다. 롤백 → 재시도 → DLQ
                    throw new IllegalStateException("확정할 선점 좌석이 맞지 않음 orderId="
                            + reservation.reservationId() + " seats=" + seatIds + " booked=" + booked);
                }
                mapper.updateItemStatus(reservation.reservationId(), "PENDING", "CONFIRMED");
                mapper.updateReservationStatus(reservation.reservationId(), "PENDING", "CONFIRMED");
                // [T-16] 좌석마다 회전 QR 티켓 발급 (같은 트랜잭션)
                ticketIssuer.issueForReservation(reservation.reservationId());
                LocalDateTime now = LocalDateTime.now(Policy.ZONE);
                outcomeListeners.orderedStream().forEach(listener -> listener.afterConfirmed(reservation, now));
                saleHooks.orderedStream().forEach(hook -> hook.afterReservationConfirmed(
                        reservation.reservationId(), reservation.eventId(), reservation.memberId()));
                // [N-03] 예매 확정 알림 (커밋 후)
                notifier.bookingConfirmed(reservation.memberId(), reservation.eventId(), seatIds.size());
                log.info("[T-08] 예매 확정 orderId={} seats={}", reservation.reservationId(), seatIds);
            }
            // 결제는 승인됐는데 예매가 이미 만료·취소됨 (좌석은 이미 다른 사람에게 갔을 수 있다) → 전액 환불
            default -> voidApprovedPayment(reservation);
        }
    }

    /**
     * [T-08] 확정할 수 없는 승인 결제를 전액 환불한다 (payment_refund ORDER_VOID → 결제 서버가 PG 취소·재시도).
     * 보통 흐름에서는 결제 진행 중인 예매를 만료·취소하지 않아 생기지 않는다. 운영 중 수동 처리나 데이터 불일치 대비.
     * TODO(확인 필요): 설계서에 없는 경우라 회원 안내 문구·관리자 알림 방식은 팀 확인 필요. 지금은 오류 로그로 남긴다
     */
    private void voidApprovedPayment(LockedReservation reservation) {
        int refunds = mapper.insertVoidRefund(reservation.reservationId());
        if (refunds > 0) {
            log.error("[T-08] 승인된 결제의 예매가 {} 상태라 전액 환불을 요청함 orderId={}",
                    reservation.status(), reservation.reservationId());
        } else {
            log.warn("[T-08] 승인 메시지가 다시 옴. {} 상태 예매의 환불은 이미 요청됐거나 대상이 아님 orderId={}",
                    reservation.status(), reservation.reservationId());
        }
    }

    /**
     * [T-06] 회원이 직접 선점을 포기한다 (공통 규칙 2 "선점 포기"). 만료 정리와 같은 반환 경로(대기열 배정 먼저)를 쓴다.
     * 결제가 시작된 예매, 그룹 예매로 배정된 좌석, 구매권·당첨 좌석 예매는 여기서 풀지 않는다 (새로 선점할 때 푸는 대상과 같다).
     * 잠금 순서: 예매 → 좌석(seat_id 오름차순)
     */
    @Transactional
    public void releaseHold(long reservationId, long memberId) {
        LockedReservation reservation = mapper.lockReservation(reservationId);
        if (reservation == null || reservation.memberId() != memberId) {
            throw new BookingException(HttpStatus.NOT_FOUND, "예매를 찾을 수 없어요.");
        }
        if (!"PENDING".equals(reservation.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "포기할 수 있는 선점이 아니에요. (" + reservation.status() + ")");
        }
        if (mapper.isPaymentInProgress(reservationId)) {
            throw new BookingException(HttpStatus.CONFLICT, "결제가 진행 중이라 선점을 포기할 수 없어요. 결과를 기다려 주세요.");
        }
        if (mapper.isOfferReservation(reservationId)) {
            throw new BookingException(HttpStatus.CONFLICT, "구매권·당첨 좌석은 그 화면에서 포기해 주세요.");
        }
        if (!mapper.findReleasablePendingIds(memberId, reservation.eventId()).contains(reservationId)) {
            throw new BookingException(HttpStatus.CONFLICT, "그룹 예매 좌석은 그룹 예매 화면에서 정리해 주세요.");
        }
        release(reservation, "CANCELLED");
    }

    /** 선점 만료 정리. 다른 서버가 처리 중인 예매는 건너뛴다 (SKIP LOCKED) */
    @Transactional
    public boolean expire(long reservationId, LocalDateTime now) {
        LockedReservation reservation = mapper.lockReservationSkipLocked(reservationId);
        if (reservation == null || !"PENDING".equals(reservation.status())) return false;
        // 결제 결과가 불명확한 동안은 재판매하지 않는다
        if (mapper.isPaymentInProgress(reservationId)) return false;
        List<Long> seatIds = mapper.findItemSeatIds(reservationId, "PENDING");
        boolean expired = mapper.lockSeatsByIds(seatIds).stream()
                .allMatch(seat -> seat.holdExpiresAt() == null || !seat.holdExpiresAt().isAfter(now));
        if (!expired) return false;
        release(reservation, "EXPIRED");
        return true;
    }

    private void release(LockedReservation reservation, String to) {
        if (!"PENDING".equals(reservation.status())) return;
        List<Long> seatIds = mapper.findItemSeatIds(reservation.reservationId(), "PENDING");
        mapper.lockSeatsByIds(seatIds);
        seatReturn.returnHeldSeats(reservation.eventId(), seatIds, reservation.memberId());
        mapper.updateItemStatus(reservation.reservationId(), "PENDING", to);
        mapper.updateReservationStatus(reservation.reservationId(), "PENDING", to);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        outcomeListeners.orderedStream().forEach(listener -> listener.afterReleased(reservation, to, now));
        log.info("[T-08] 좌석 반환 orderId={} status={} seats={}", reservation.reservationId(), to, seatIds);
    }
}
