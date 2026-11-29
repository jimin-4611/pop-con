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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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
 *   <li>가격·총액은 서버가 room_inventory 가격으로 계산한다. 화면 값은 쓰지 않는다.</li>
 *   <li>취소·만료는 예약 행을 먼저 잠그고(FOR UPDATE) 날짜 오름차순으로 재고를 돌려준다.</li>
 *   <li>알림은 NotificationService.notifyAfterCommit (커밋 후, 롤백되면 안 나감).</li>
 * </ul>
 * TODO(확인 필요): 결제. 결제 서버(payment-server)와 payment.order_type이 RESERVATION/TRANSFER만 받아서
 * 지금은 테스트 확정(confirmTestPayment)만 있다. order_type에 STAY가 생기면 PaymentServerClient.checkout("STAY", ...)으로 바꾼다.
 * TODO(확인 필요): 확정 예약 취소 시 환불 (결제가 붙은 뒤). 회원당 동시 결제 대기 예약 수 제한.
 */
@Service
public class StayBookingService {
    private static final Logger log = LoggerFactory.getLogger(StayBookingService.class);

    static final String MY_LINK = "/popspot/?tab=my-stays";
    static final String PARTNER_LINK = "/popspot/?tab=partner";

    private final StayMapper stayMapper;
    private final StayReservationMapper mapper;
    private final NotificationService notifications;

    /** 테스트 결제 확정을 허용할지. 실제 결제가 붙으면 운영에서는 false로 둔다 */
    @Value("${popcon.stay.test-payment:true}")
    boolean testPaymentEnabled = true;

    public StayBookingService(StayMapper stayMapper, StayReservationMapper mapper, NotificationService notifications) {
        this.stayMapper = stayMapper;
        this.mapper = mapper;
        this.notifications = notifications;
    }

    @Transactional
    public ReservationResult reserve(long memberId, ReserveRequest request) {
        LocalDateTime now = now();
        LocalDate today = now.toLocalDate();
        requireBookableMember(memberId);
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

    /**
     * 테스트 결제 확정. 결제 대기(PENDING)이고 결제 제한 시각 전이면 CONFIRMED.
     * 이미 확정된 예약이면 그대로 돌려준다 (버튼 연타).
     */
    @Transactional
    public ReservationResult confirmTestPayment(long memberId, long stayReservationId) {
        if (!testPaymentEnabled) {
            throw new StayException(HttpStatus.FORBIDDEN, "이 환경에서는 숙소 결제를 아직 쓸 수 없어요.");
        }
        LocalDateTime now = now();
        StayReservation reservation = lock(stayReservationId, memberId);
        if (StayReservation.CONFIRMED.equals(reservation.getStatus())) return result(reservation, now);
        if (!StayReservation.PENDING.equals(reservation.getStatus())) {
            throw new StayException(HttpStatus.CONFLICT, "결제할 수 없는 예약이에요.");
        }
        if (reservation.getExpiresAt() == null || !reservation.getExpiresAt().isAfter(now)) {
            throw new StayException(HttpStatus.CONFLICT, "결제 시간이 지났어요. 다시 예약해 주세요.");
        }
        mapper.confirm(stayReservationId);
        reservation.setStatus(StayReservation.CONFIRMED);
        reservation.setExpiresAt(null);
        String stayName = mapper.findStayName(reservation.getStayId());
        String period = period(reservation);
        notifications.notifyAfterCommit(memberId, NotificationType.STAY, "숙소 예약이 확정됐어요",
                stayName + " · " + period, MY_LINK);
        Long owner = mapper.findStayOwner(reservation.getStayId());
        if (owner != null) {
            notifications.notifyAfterCommit(owner, NotificationType.STAY, "새 숙소 예약이 들어왔어요",
                    stayName + " · " + period + " · " + reservation.getGuestCount() + "명", PARTNER_LINK);
        }
        return result(reservation, now);
    }

    /** 결제 대기 예약은 언제든, 확정 예약은 취소 기한까지 */
    @Transactional
    public ReservationResult cancel(long memberId, long stayReservationId) {
        LocalDateTime now = now();
        StayReservation reservation = lock(stayReservationId, memberId);
        String status = reservation.getStatus();
        if (!StayReservation.PENDING.equals(status) && !StayReservation.CONFIRMED.equals(status)) {
            throw new StayException(HttpStatus.CONFLICT, "이미 취소됐거나 만료된 예약이에요.");
        }
        boolean confirmed = StayReservation.CONFIRMED.equals(status);
        if (confirmed && !StayRules.cancellable(reservation.getCheckInDate(), now.toLocalDate())) {
            throw new StayException(HttpStatus.CONFLICT,
                    "체크인 " + Policy.STAY_CANCEL_DEADLINE_DAYS + "일 전 날까지만 취소할 수 있어요.");
        }
        returnNights(stayReservationId);
        mapper.close(stayReservationId, StayReservation.CANCELLED, now);
        reservation.setStatus(StayReservation.CANCELLED);
        reservation.setExpiresAt(null);
        if (confirmed) {
            String stayName = mapper.findStayName(reservation.getStayId());
            notifications.notifyAfterCommit(memberId, NotificationType.STAY, "숙소 예약이 취소됐어요",
                    stayName + " · " + period(reservation), MY_LINK);
            Long owner = mapper.findStayOwner(reservation.getStayId());
            if (owner != null) {
                notifications.notifyAfterCommit(owner, NotificationType.STAY, "숙소 예약이 취소됐어요",
                        stayName + " · " + period(reservation), PARTNER_LINK);
            }
        }
        return result(reservation, now);
    }

    /** [B-05] 결제 시간이 지난 결제 대기 예약을 만료시키고 재고를 돌려준다. 이미 처리됐으면 false */
    @Transactional
    public boolean expire(long stayReservationId, LocalDateTime now) {
        StayReservation reservation = mapper.lockReservation(stayReservationId, null);
        if (reservation == null || !StayReservation.PENDING.equals(reservation.getStatus())
                || reservation.getExpiresAt() == null || reservation.getExpiresAt().isAfter(now)) {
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
        boolean payable = pending && testPaymentEnabled && row.expiresAt() != null && row.expiresAt().isAfter(now);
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

    private void requireBookableMember(long memberId) {
        BookingMember member = mapper.findBookingMember(memberId);
        if (member == null || !"ACTIVE".equals(member.status())) {
            throw new StayException(HttpStatus.FORBIDDEN, "지금은 숙소를 예약할 수 없는 계정이에요.");
        }
        if (!member.emailVerified()) {
            throw new StayException(HttpStatus.FORBIDDEN, "이메일 인증을 마치면 숙소를 예약할 수 있어요.");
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
