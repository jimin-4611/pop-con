package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.domain.StayReservation;
import com.popcon.stay.dto.StayDtos.BookingMember;
import com.popcon.stay.dto.StayDtos.MyReservation;
import com.popcon.stay.dto.StayDtos.MyReservationRow;
import com.popcon.stay.dto.StayDtos.NightPrice;
import com.popcon.stay.dto.StayDtos.ReservationNight;
import com.popcon.stay.dto.StayDtos.ReservationResult;
import com.popcon.stay.dto.StayDtos.ReserveRequest;
import com.popcon.stay.dto.StayDtos.ReviewRequest;
import com.popcon.stay.mapper.StayMapper;
import com.popcon.stay.mapper.StayReservationMapper;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPhase;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import com.popcon.orderpayment.service.PayableOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * [B-04] 숙소 예약, [B-05] 취소·결제 시간 만료, [B-06] 체크아웃 후 리뷰.
 * <ul>
 *   <li>재고 차감은 AGENTS.md 4장 ② 조건부 UPDATE. 체크인부터 날짜 오름차순으로 한 박씩 차감하고,
 *       한 박이라도 0행이면 예외로 트랜잭션 전체를 되돌린다 (앞에서 차감한 박도 함께 롤백).</li>
 *   <li>가격·총액은 서버가 room_inventory 가격으로 계산한다. 화면 값은 쓰지 않는다. 예약은 READ COMMITTED로 돌려
 *       가격을 트랜잭션 시작 때 스냅샷이 아니라 차감 시점의 최신 값으로 읽는다.</li>
 *   <li>취소·만료는 예약 행을 먼저 잠그고(FOR UPDATE) 날짜 오름차순으로 재고를 돌려준다.</li>
 *   <li>알림은 NotificationService.notifyAfterCommit (커밋 후, 롤백되면 안 나감).</li>
 * </ul>
 * 결제: 결제 서버(payment.order_type = STAY)가 예약 행을 잠그고 예약 상세 합계로 금액을 확인한 뒤 승인하고,
 * 확정은 결제 결과 메시지(applyPaymentResult)로 한다. 결제가 진행 중이거나 승인된 결제 대기 예약은 만료·취소하지 않는다.
 * 결제한 예약을 취소 기한 안에 취소하면 전액 환불 요청(payment_refund CANCEL)을 남긴다.
 * 결제 서버가 없는 환경의 결제 건너뛰기(테스트)는 OrderPaymentService가 popcon.payment.allow-skip을 확인한 뒤 부른다.
 * 회원당 동시 결제 대기 예약은 Policy.STAY_MAX_PENDING_PER_MEMBER건까지 (회원 행 잠금 → 재고 행 순서).
 */
@Service
public class StayBookingService implements PayableOrder {
    private static final Logger log = LoggerFactory.getLogger(StayBookingService.class);

    static final String MY_LINK = "/popspot/?tab=my-stays";
    static final String PARTNER_LINK = "/popspot/?tab=partner";

    private final StayMapper stayMapper;
    private final StayReservationMapper mapper;
    private final NotificationService notifications;
    private final OrderPaymentLedger payments;

    public StayBookingService(StayMapper stayMapper, StayReservationMapper mapper, NotificationService notifications,
                              OrderPaymentLedger payments) {
        this.stayMapper = stayMapper;
        this.mapper = mapper;
        this.notifications = notifications;
        this.payments = payments;
    }

    @Override
    public OrderPaymentType type() {
        return OrderPaymentType.STAY;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReservationResult reserve(long memberId, ReserveRequest request) {
        LocalDateTime now = now();
        LocalDate today = now.toLocalDate();
        requireBookableMember(memberId, now);
        if (request.stayId() == null || request.roomTypeId() == null) throw StayRules.bad("숙소와 객실을 골라 주세요.");
        Stay stay = stayMapper.findById(request.stayId());
        if (stay == null || !Stay.APPROVED.equals(stay.getStatus())) {
            throw new StayException(HttpStatus.NOT_FOUND, "예약할 수 없는 숙소예요.");
        }
        if (stay.getOwnerMemberId() != null && stay.getOwnerMemberId() == memberId) {
            throw new StayException(HttpStatus.FORBIDDEN, "내 숙소는 예약할 수 없어요.");
        }
        RoomType room = stayMapper.findRoomType(stay.getStayId(), request.roomTypeId());
        if (room == null || !RoomType.ACTIVE.equals(room.getStatus())) {
            throw new StayException(HttpStatus.NOT_FOUND, "예약할 수 없는 객실이에요.");
        }
        int nights = StayRules.nights(request.checkIn(), request.checkOut(), today);
        int qty = StayRules.requiredInt(request.qty(), 1, Policy.STAY_MAX_ROOMS, "객실 수");
        int guests = StayRules.requiredInt(request.guestCount(), 1, room.getCapacity() * qty, "투숙 인원");
        String guestName = StayRules.requiredText(request.guestName(), 50, "투숙자 이름");
        String guestPhone = StayRules.phone(request.guestPhone(), true);
        // 행사 상세에서 들어온 예약만 행사와 묶는다. 보이지 않는 행사면 묶지 않는다
        Long eventId = request.eventId() != null && mapper.countVisibleEvent(request.eventId()) == 1 ? request.eventId() : null;

        // ② 조건부 UPDATE, 날짜 오름차순 (교착 방지)
        for (LocalDate day = request.checkIn(); day.isBefore(request.checkOut()); day = day.plusDays(1)) {
            if (mapper.decreaseInventory(room.getRoomTypeId(), day, qty) != 1) {
                throw new StayException(HttpStatus.CONFLICT,
                        label(day) + " 남은 객실이 부족해요. 다른 날짜나 객실을 골라 주세요.");
            }
        }
        // 차감한 날짜 행은 이 트랜잭션이 X 잠금을 쥐고 있어 관계자가 가격을 바꾸지 못한다. READ COMMITTED라 문장마다
        // 최신 커밋 값(+ 이 트랜잭션의 차감)을 읽으므로, 차감과 가격 조회가 서로 다른 시점의 행을 보지 않는다
        List<NightPrice> prices = mapper.findNightPrices(room.getRoomTypeId(), request.checkIn(), request.checkOut());
        if (prices.size() != nights) {
            throw new IllegalStateException("[B-04] 차감한 박 수와 가격 행 수가 다름 roomTypeId=" + room.getRoomTypeId());
        }
        long total = prices.stream().mapToLong(NightPrice::price).sum() * qty;
        if (total > Integer.MAX_VALUE) throw StayRules.bad("한 번에 예약할 수 있는 금액을 넘었어요.");

        StayReservation reservation = new StayReservation();
        reservation.setStayId(stay.getStayId());
        reservation.setMemberId(memberId);
        reservation.setEventId(eventId);
        reservation.setCheckInDate(request.checkIn());
        reservation.setCheckOutDate(request.checkOut());
        reservation.setGuestCount(guests);
        reservation.setGuestName(guestName);
        reservation.setGuestPhone(guestPhone);
        reservation.setTotalAmount((int) total);
        reservation.setStatus(StayReservation.PENDING);
        reservation.setExpiresAt(now.plusMinutes(Policy.STAY_PAYMENT_MINUTES));
        mapper.insertReservation(reservation);
        mapper.insertItems(reservation.getStayReservationId(), room.getRoomTypeId(), qty, prices);
        return result(reservation, now);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderSnapshot findOrder(long memberId, long stayReservationId) {
        StayReservation reservation = mapper.findReservation(stayReservationId, memberId);
        if (reservation == null) return null;
        OrderPhase phase = switch (reservation.getStatus()) {
            case StayReservation.PENDING -> OrderPhase.PENDING;
            case StayReservation.CONFIRMED -> OrderPhase.PAID;
            case StayReservation.EXPIRED -> OrderPhase.EXPIRED;
            default -> OrderPhase.CANCELLED;
        };
        return new OrderSnapshot(phase, reservation.getStatus(), reservation.getTotalAmount(), reservation.getExpiresAt());
    }

    /**
     * 결제 결과 반영. 예약 행을 잠근 뒤 판단한다.
     * 승인: PENDING이면 CONFIRMED (결제 중에는 만료하지 않으므로 결제 제한 시각은 보지 않는다).
     * 거절: PENDING이면 재고를 날짜 오름차순으로 돌려주고 CANCELLED.
     */
    @Override
    @Transactional
    public void applyPaymentResult(long stayReservationId, boolean approved) {
        StayReservation reservation = mapper.lockReservation(stayReservationId, null);
        if (reservation == null) {
            log.error("[B-04] 결제 결과의 숙소 예약이 없음 stayReservationId={}", stayReservationId);
            return;
        }
        String status = reservation.getStatus();
        if (!approved) {
            if (StayReservation.PENDING.equals(status)) {
                returnNights(stayReservationId);
                mapper.close(stayReservationId, StayReservation.CANCELLED, now());
                log.info("[B-04] 결제 실패로 숙소 예약 취소, 재고 반환 stayReservationId={}", stayReservationId);
            }
            return;
        }
        switch (status) {
            case StayReservation.CONFIRMED ->
                    log.info("[B-04] 이미 확정된 숙소 예약, 중복 메시지 무시 stayReservationId={}", stayReservationId);
            case StayReservation.PENDING -> {
                mapper.confirm(stayReservationId);
                notifyConfirmed(reservation);
            }
            default -> {
                // 결제 중에는 만료·취소하지 않으므로 여기 오면 데이터 불일치다. 돈은 돌려준다
                if (payments.requestRefund(OrderPaymentType.STAY, List.of(stayReservationId), RefundReason.ORDER_VOID) > 0) {
                    log.error("[B-04] 승인된 결제의 숙소 예약이 {} 상태. 환불 요청 stayReservationId={}", status,
                            stayReservationId);
                }
            }
        }
    }

    /** 결제 서버가 없는 환경의 결제 건너뛰기(테스트). 결제 대기이고 결제 제한 시각 전이면 CONFIRMED. 이미 확정이면 그대로 */
    @Override
    @Transactional
    public void confirmWithoutPayment(long memberId, long stayReservationId) {
        LocalDateTime now = now();
        StayReservation reservation = lock(stayReservationId, memberId);
        if (StayReservation.CONFIRMED.equals(reservation.getStatus())) return;
        if (!StayReservation.PENDING.equals(reservation.getStatus())) {
            throw new StayException(HttpStatus.CONFLICT, "결제할 수 없는 예약이에요.");
        }
        if (reservation.getExpiresAt() == null || !reservation.getExpiresAt().isAfter(now)) {
            throw new StayException(HttpStatus.CONFLICT, "결제 시간이 지났어요. 다시 예약해 주세요.");
        }
        mapper.confirm(stayReservationId);
        notifyConfirmed(reservation);
    }

    private void notifyConfirmed(StayReservation reservation) {
        String stayName = mapper.findStayName(reservation.getStayId());
        String period = period(reservation);
        notifications.notifyAfterCommit(reservation.getMemberId(), NotificationType.STAY, "숙소 예약이 확정됐어요",
                stayName + " · " + period, MY_LINK);
        Long owner = mapper.findStayOwner(reservation.getStayId());
        if (owner != null) {
            notifications.notifyAfterCommit(owner, NotificationType.STAY, "새 숙소 예약이 들어왔어요",
                    stayName + " · " + period + " · " + reservation.getGuestCount() + "명", PARTNER_LINK);
        }
    }

    /**
     * 결제 대기 예약은 언제든(결제가 진행 중이면 막는다), 확정 예약은 취소 기한까지.
     * 결제한 확정 예약은 전액 환불 요청(payment_refund CANCEL)을 같은 트랜잭션에 남긴다.
     */
    @Transactional
    public ReservationResult cancel(long memberId, long stayReservationId) {
        LocalDateTime now = now();
        StayReservation reservation = lock(stayReservationId, memberId);
        String status = reservation.getStatus();
        if (!StayReservation.PENDING.equals(status) && !StayReservation.CONFIRMED.equals(status)) {
            throw new StayException(HttpStatus.CONFLICT, "이미 취소됐거나 만료된 예약이에요.");
        }
        boolean confirmed = StayReservation.CONFIRMED.equals(status);
        if (!confirmed && payments.isPaymentActive(OrderPaymentType.STAY, stayReservationId)) {
            throw new StayException(HttpStatus.CONFLICT, "결제를 처리하고 있어요. 잠시 뒤 다시 확인해 주세요.");
        }
        if (confirmed && !StayRules.cancellable(reservation.getCheckInDate(), now.toLocalDate())) {
            throw new StayException(HttpStatus.CONFLICT,
                    "체크인 " + Policy.STAY_CANCEL_DEADLINE_DAYS + "일 전 날까지만 취소할 수 있어요.");
        }
        returnNights(stayReservationId);
        mapper.close(stayReservationId, StayReservation.CANCELLED, now);
        reservation.setStatus(StayReservation.CANCELLED);
        reservation.setExpiresAt(null);
        if (confirmed) {
            boolean refunded = payments.requestRefund(OrderPaymentType.STAY, List.of(stayReservationId),
                    RefundReason.CANCEL) > 0;
            String stayName = mapper.findStayName(reservation.getStayId());
            notifications.notifyAfterCommit(memberId, NotificationType.STAY, "숙소 예약이 취소됐어요",
                    stayName + " · " + period(reservation) + (refunded ? " · 결제한 금액은 환불돼요." : ""), MY_LINK);
            Long owner = mapper.findStayOwner(reservation.getStayId());
            if (owner != null) {
                notifications.notifyAfterCommit(owner, NotificationType.STAY, "숙소 예약이 취소됐어요",
                        stayName + " · " + period(reservation), PARTNER_LINK);
            }
        }
        return result(reservation, now);
    }

    /** [B-05] 결제 시간이 지난 결제 대기 예약을 만료시키고 재고를 돌려준다. 이미 처리됐거나 결제가 진행 중이면 false */
    @Transactional
    public boolean expire(long stayReservationId, LocalDateTime now) {
        StayReservation reservation = mapper.lockReservation(stayReservationId, null);
        if (reservation == null || !StayReservation.PENDING.equals(reservation.getStatus())
                || reservation.getExpiresAt() == null || reservation.getExpiresAt().isAfter(now)
                || payments.isPaymentActive(OrderPaymentType.STAY, stayReservationId)) {
            return false;
        }
        returnNights(stayReservationId);
        mapper.close(stayReservationId, StayReservation.EXPIRED, now);
        notifications.notifyAfterCommit(reservation.getMemberId(), NotificationType.STAY,
                "결제 시간이 지나 숙소 예약이 취소됐어요",
                mapper.findStayName(reservation.getStayId()) + " · " + period(reservation), MY_LINK);
        return true;
    }

    @Transactional
    public void review(long memberId, long stayReservationId, ReviewRequest request) {
        int rating = StayRules.requiredInt(request.rating(), 1, 5, "별점");
        String content = StayRules.requiredText(request.content(), 2000, "리뷰 내용");
        StayReservation reservation = lock(stayReservationId, memberId);
        if (!StayReservation.CONFIRMED.equals(reservation.getStatus())) {
            throw new StayException(HttpStatus.CONFLICT, "확정된 예약만 리뷰를 쓸 수 있어요.");
        }
        if (now().toLocalDate().isBefore(reservation.getCheckOutDate())) {
            throw new StayException(HttpStatus.CONFLICT, "체크아웃한 뒤에 리뷰를 쓸 수 있어요.");
        }
        try {
            mapper.insertReview(reservation.getStayId(), stayReservationId, memberId, rating, content);
        } catch (DuplicateKeyException e) {
            throw new StayException(HttpStatus.CONFLICT, "이 예약의 리뷰는 이미 썼어요.");
        }
        mapper.refreshRating(reservation.getStayId());
    }

    @Transactional(readOnly = true)
    public PageResponse<MyReservation> myReservations(long memberId, PageRequest page) {
        LocalDateTime now = now();
        List<MyReservation> rows = mapper.findMyReservations(memberId, page).stream()
                .map(row -> toMyReservation(row, now))
                .toList();
        return new PageResponse<>(rows, mapper.countMyReservations(memberId), page);
    }

    MyReservation toMyReservation(MyReservationRow row, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        boolean pending = StayReservation.PENDING.equals(row.status());
        boolean confirmed = StayReservation.CONFIRMED.equals(row.status());
        boolean payable = pending && row.expiresAt() != null && row.expiresAt().isAfter(now);
        boolean cancellable = (pending && row.expiresAt() != null && row.expiresAt().isAfter(now))
                || (confirmed && StayRules.cancellable(row.checkInDate(), today));
        boolean reviewable = confirmed && !row.reviewed() && !today.isBefore(row.checkOutDate());
        int nights = (int) ChronoUnit.DAYS.between(row.checkInDate(), row.checkOutDate());
        return new MyReservation(row.stayReservationId(), row.stayId(), row.stayName(), row.imageUrl(),
                row.roomTypeName(), row.qty(), row.checkInDate(), row.checkOutDate(), nights, row.guestCount(),
                row.guestName(), row.totalAmount(), row.status(), pending ? row.expiresAt() : null, row.createdAt(),
                payable, cancellable, reviewable, row.reviewed(), row.eventId());
    }

    /** 예약 상세를 날짜 오름차순으로 돌며 재고를 돌려준다. 어긋나면 예외로 전체를 되돌린다 */
    private void returnNights(long stayReservationId) {
        for (ReservationNight night : mapper.findNights(stayReservationId)) {
            if (mapper.returnInventory(night.roomTypeId(), night.stayDate(), night.qty()) != 1) {
                log.error("[B-05] 재고 반환 실패 reservationId={} roomTypeId={} date={}", stayReservationId,
                        night.roomTypeId(), night.stayDate());
                throw new IllegalStateException("[B-05] 숙소 재고를 돌려주지 못했습니다. reservationId=" + stayReservationId);
            }
        }
    }

    private void requireBookableMember(long memberId, LocalDateTime now) {
        BookingMember member = mapper.lockBookingMember(memberId);
        if (member == null || !"ACTIVE".equals(member.status())) {
            throw new StayException(HttpStatus.FORBIDDEN, "지금은 숙소를 예약할 수 없는 계정이에요.");
        }
        if (!member.emailVerified()) {
            throw new StayException(HttpStatus.FORBIDDEN, "이메일 인증을 마치면 숙소를 예약할 수 있어요.");
        }
        // 한 계정이 결제하지 않는 예약을 반복해 재고를 모두 잡아 두지 못하게 (회원 행을 잠근 뒤 센다)
        if (mapper.countPendingReservations(memberId, now) >= Policy.STAY_MAX_PENDING_PER_MEMBER) {
            throw new StayException(HttpStatus.CONFLICT, "결제를 기다리는 숙소 예약이 " + Policy.STAY_MAX_PENDING_PER_MEMBER
                    + "건 있어요. 먼저 결제하거나 취소해 주세요.");
        }
    }

    private StayReservation lock(long stayReservationId, long memberId) {
        StayReservation reservation = mapper.lockReservation(stayReservationId, memberId);
        if (reservation == null) throw new StayException(HttpStatus.NOT_FOUND, "예약을 찾을 수 없어요.");
        return reservation;
    }

    private static ReservationResult result(StayReservation reservation, LocalDateTime now) {
        return new ReservationResult(reservation.getStayReservationId(), reservation.getStatus(),
                reservation.getTotalAmount(), reservation.getExpiresAt(), now);
    }

    private static String period(StayReservation reservation) {
        return label(reservation.getCheckInDate()) + " ~ " + label(reservation.getCheckOutDate());
    }

    private static String label(LocalDate day) {
        return day.getMonthValue() + "월 " + day.getDayOfMonth() + "일";
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).withNano(0);
    }
}
