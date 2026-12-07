package com.popcon.stay.service;

import com.popcon.common.constant.Policy;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import com.popcon.stay.domain.RoomType;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.domain.StayReservation;
import com.popcon.stay.dto.StayDtos.BookingMember;
import com.popcon.stay.dto.StayDtos.MyReservationRow;
import com.popcon.stay.dto.StayDtos.NightPrice;
import com.popcon.stay.dto.StayDtos.ReservationNight;
import com.popcon.stay.dto.StayDtos.ReserveRequest;
import com.popcon.stay.dto.StayDtos.ReviewRequest;
import com.popcon.stay.mapper.StayMapper;
import com.popcon.stay.mapper.StayReservationMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [B-04][B-05][B-06] 숙소 예약·결제 결과 반영·취소(환불)·만료·리뷰 규칙 */
class StayBookingServiceTest {

    private static final long MEMBER = 11L;
    private static final long OWNER = 22L;
    private static final long STAY = 3L;
    private static final long ROOM = 30L;

    private StayMapper stayMapper;
    private StayReservationMapper mapper;
    private NotificationService notifications;
    private OrderPaymentLedger payments;
    private StayBookingService service;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        stayMapper = mock(StayMapper.class);
        mapper = mock(StayReservationMapper.class);
        notifications = mock(NotificationService.class);
        payments = mock(OrderPaymentLedger.class);
        service = new StayBookingService(stayMapper, mapper, notifications, payments);
        today = LocalDate.now(Policy.ZONE);

        when(mapper.lockBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, "ACTIVE", true));
        Stay stay = new Stay();
        stay.setStayId(STAY);
        stay.setOwnerMemberId(OWNER);
        stay.setStatus(Stay.APPROVED);
        when(stayMapper.findById(STAY)).thenReturn(stay);
        RoomType room = new RoomType();
        room.setRoomTypeId(ROOM);
        room.setStayId(STAY);
        room.setCapacity(2);
        room.setStatus(RoomType.ACTIVE);
        when(stayMapper.findRoomType(STAY, ROOM)).thenReturn(room);
        when(mapper.findStayName(STAY)).thenReturn("팝콘 스테이");
        when(mapper.findStayOwner(STAY)).thenReturn(OWNER);
    }

    private ReserveRequest request(LocalDate checkIn, LocalDate checkOut, int qty, int guests) {
        return new ReserveRequest(STAY, ROOM, qty, checkIn, checkOut, guests, "홍길동", "010-1234-5678", null);
    }

    @Test
    void 예약하면_날짜_오름차순으로_한_박씩_차감하고_서버_가격으로_총액을_계산한다() {
        LocalDate in = today.plusDays(10);
        LocalDate out = in.plusDays(3);
        when(mapper.decreaseInventory(eq(ROOM), any(), eq(2))).thenReturn(1);
        when(mapper.findNightPrices(ROOM, in, out)).thenReturn(List.of(
                new NightPrice(in, 50000), new NightPrice(in.plusDays(1), 60000), new NightPrice(in.plusDays(2), 70000)));
        doAnswer(invocation -> {
            invocation.<StayReservation>getArgument(0).setStayReservationId(900L);
            return 1;
        }).when(mapper).insertReservation(any());

        var result = service.reserve(MEMBER, request(in, out, 2, 4));

        InOrder order = inOrder(mapper);
        order.verify(mapper).decreaseInventory(ROOM, in, 2);
        order.verify(mapper).decreaseInventory(ROOM, in.plusDays(1), 2);
        order.verify(mapper).decreaseInventory(ROOM, in.plusDays(2), 2);
        order.verify(mapper).findNightPrices(ROOM, in, out);
        order.verify(mapper).insertReservation(any());
        assertThat(result.stayReservationId()).isEqualTo(900L);
        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.totalAmount()).isEqualTo((50000 + 60000 + 70000) * 2);
        assertThat(result.expiresAt()).isEqualTo(result.serverNow().plusMinutes(Policy.STAY_PAYMENT_MINUTES));

        ArgumentCaptor<StayReservation> saved = ArgumentCaptor.forClass(StayReservation.class);
        verify(mapper).insertReservation(saved.capture());
        assertThat(saved.getValue().getGuestPhone()).isEqualTo("01012345678");
        verify(mapper).insertItems(eq(900L), eq(ROOM), eq(2), any());
    }

    @Test
    void 예약은_READ_COMMITTED라_차감_뒤_가격을_시작_때_스냅샷이_아니라_최신_값으로_읽는다() throws Exception {
        // 관계자가 그 사이 가격을 바꿨거나 날짜 행을 새로 열었어도 차감한 행과 같은 시점의 가격으로 총액을 낸다
        Transactional tx = StayBookingService.class
                .getMethod("reserve", long.class, ReserveRequest.class)
                .getAnnotation(Transactional.class);

        assertThat(tx.isolation()).isEqualTo(Isolation.READ_COMMITTED);
    }

    @Test
    void 차감한_박_수와_가격_행_수가_다르면_예약을_만들지_않는다() {
        LocalDate in = today.plusDays(10);
        LocalDate out = in.plusDays(2);
        when(mapper.decreaseInventory(eq(ROOM), any(), eq(1))).thenReturn(1);
        when(mapper.findNightPrices(ROOM, in, out)).thenReturn(List.of(new NightPrice(in, 50000)));

        assertThatThrownBy(() -> service.reserve(MEMBER, request(in, out, 1, 2)))
                .isInstanceOf(IllegalStateException.class);
        verify(mapper, never()).insertReservation(any());
    }

    @Test
    void 한_박이라도_재고가_없으면_예외로_전체를_되돌리고_예약을_만들지_않는다() {
        LocalDate in = today.plusDays(10);
        when(mapper.decreaseInventory(ROOM, in, 1)).thenReturn(1);
        when(mapper.decreaseInventory(ROOM, in.plusDays(1), 1)).thenReturn(0);

        assertThatThrownBy(() -> service.reserve(MEMBER, request(in, in.plusDays(3), 1, 2)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).decreaseInventory(ROOM, in.plusDays(2), 1);
        verify(mapper, never()).insertReservation(any());
    }

    @Test
    void 예약_입력값을_검사한다() {
        LocalDate in = today.plusDays(5);
        // 객실 정원 초과
        assertBad(() -> service.reserve(MEMBER, request(in, in.plusDays(1), 1, 3)));
        // 지난 날짜
        assertBad(() -> service.reserve(MEMBER, request(today.minusDays(1), today.plusDays(1), 1, 1)));
        // 체크아웃이 체크인보다 앞
        assertBad(() -> service.reserve(MEMBER, request(in, in, 1, 1)));
        // 최대 박 수 초과
        assertBad(() -> service.reserve(MEMBER, request(in, in.plusDays(Policy.STAY_MAX_NIGHTS + 1L), 1, 1)));
        // 최대 객실 수 초과
        assertBad(() -> service.reserve(MEMBER, request(in, in.plusDays(1), Policy.STAY_MAX_ROOMS + 1, 1)));
        verify(mapper, never()).decreaseInventory(anyLong(), any(), anyInt());
    }

    @Test
    void 내_숙소와_이메일_미인증_회원은_예약할_수_없다() {
        LocalDate in = today.plusDays(5);
        when(mapper.lockBookingMember(OWNER)).thenReturn(new BookingMember(OWNER, "ACTIVE", true));
        assertThatThrownBy(() -> service.reserve(OWNER, request(in, in.plusDays(1), 1, 1)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        when(mapper.lockBookingMember(MEMBER)).thenReturn(new BookingMember(MEMBER, "ACTIVE", false));
        assertThatThrownBy(() -> service.reserve(MEMBER, request(in, in.plusDays(1), 1, 1)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(mapper, never()).decreaseInventory(anyLong(), any(), anyInt());
    }

    @Test
    void 결제_대기_예약이_한도만큼_있으면_재고를_잡지_않는다() {
        LocalDate in = today.plusDays(5);
        when(mapper.countPendingReservations(eq(MEMBER), any())).thenReturn(Policy.STAY_MAX_PENDING_PER_MEMBER);

        assertThatThrownBy(() -> service.reserve(MEMBER, request(in, in.plusDays(1), 1, 1)))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).decreaseInventory(anyLong(), any(), anyInt());
        verify(mapper, never()).insertReservation(any());

        // 회원 행을 잠근 뒤에 센다 (같은 회원의 동시 요청이 함께 통과하지 않게)
        InOrder order = inOrder(mapper);
        order.verify(mapper).lockBookingMember(MEMBER);
        order.verify(mapper).countPendingReservations(eq(MEMBER), any());
    }

    private StayReservation reservation(String status, LocalDate checkIn, LocalDateTime expiresAt) {
        StayReservation reservation = new StayReservation();
        reservation.setStayReservationId(900L);
        reservation.setStayId(STAY);
        reservation.setMemberId(MEMBER);
        reservation.setCheckInDate(checkIn);
        reservation.setCheckOutDate(checkIn.plusDays(2));
        reservation.setGuestCount(2);
        reservation.setStatus(status);
        reservation.setExpiresAt(expiresAt);
        reservation.setTotalAmount(100000);
        return reservation;
    }

    @Test
    void 확정_예약을_취소하면_날짜_오름차순으로_재고를_돌려주고_커밋_후_알린다() {
        LocalDate in = today.plusDays(5);
        when(mapper.lockReservation(900L, MEMBER)).thenReturn(reservation("CONFIRMED", in, null));
        when(mapper.findNights(900L)).thenReturn(List.of(new ReservationNight(ROOM, in, 1),
                new ReservationNight(ROOM, in.plusDays(1), 1)));
        when(mapper.returnInventory(eq(ROOM), any(), eq(1))).thenReturn(1);

        var result = service.cancel(MEMBER, 900L);

        InOrder order = inOrder(mapper);
        order.verify(mapper).lockReservation(900L, MEMBER);
        order.verify(mapper).returnInventory(ROOM, in, 1);
        order.verify(mapper).returnInventory(ROOM, in.plusDays(1), 1);
        order.verify(mapper).close(eq(900L), eq("CANCELLED"), any());
        assertThat(result.status()).isEqualTo("CANCELLED");
        verify(payments).requestRefund(OrderPaymentType.STAY, List.of(900L), RefundReason.CANCEL);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.STAY), anyString(), anyString(), anyString());
        verify(notifications).notifyAfterCommit(eq(OWNER), eq(NotificationType.STAY), anyString(), anyString(), anyString());
    }

    @Test
    void 결제가_진행_중인_결제_대기_예약은_취소하지_않는다() {
        when(mapper.lockReservation(900L, MEMBER))
                .thenReturn(reservation("PENDING", today.plusDays(5), LocalDateTime.now(Policy.ZONE).plusMinutes(5)));
        when(payments.isPaymentActive(OrderPaymentType.STAY, 900L)).thenReturn(true);

        assertThatThrownBy(() -> service.cancel(MEMBER, 900L)).hasMessageContaining("결제를 처리하고 있어요");
        verify(mapper, never()).returnInventory(anyLong(), any(), anyInt());
        verify(mapper, never()).close(anyLong(), any(), any());
    }

    @Test
    void 결제_승인은_결제_대기_예약을_확정하고_같은_메시지가_다시_와도_한_번만_알린다() {
        when(mapper.lockReservation(900L, null))
                .thenReturn(reservation("PENDING", today.plusDays(5), LocalDateTime.now(Policy.ZONE).minusMinutes(1)))
                .thenReturn(reservation("CONFIRMED", today.plusDays(5), null));
        when(mapper.findStayOwner(STAY)).thenReturn(OWNER);

        service.applyPaymentResult(900L, true);
        service.applyPaymentResult(900L, true);

        verify(mapper).confirm(900L);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.STAY), anyString(), anyString(), anyString());
        verify(notifications).notifyAfterCommit(eq(OWNER), eq(NotificationType.STAY), anyString(), anyString(), anyString());
        verify(payments, never()).requestRefund(any(), any(), any());
    }

    @Test
    void 결제_거절은_재고를_날짜_오름차순으로_돌려주고_예약을_취소한다() {
        LocalDate in = today.plusDays(5);
        when(mapper.lockReservation(900L, null))
                .thenReturn(reservation("PENDING", in, LocalDateTime.now(Policy.ZONE).plusMinutes(5)))
                .thenReturn(reservation("CANCELLED", in, null));
        when(mapper.findNights(900L)).thenReturn(List.of(new ReservationNight(ROOM, in, 1),
                new ReservationNight(ROOM, in.plusDays(1), 1)));
        when(mapper.returnInventory(eq(ROOM), any(), eq(1))).thenReturn(1);

        service.applyPaymentResult(900L, false);
        service.applyPaymentResult(900L, false);

        InOrder order = inOrder(mapper);
        order.verify(mapper).returnInventory(ROOM, in, 1);
        order.verify(mapper).returnInventory(ROOM, in.plusDays(1), 1);
        order.verify(mapper).close(eq(900L), eq("CANCELLED"), any());
        verify(mapper, never()).confirm(anyLong());
    }

    @Test
    void 승인됐는데_예약이_이미_닫혀_있으면_환불을_남긴다() {
        when(mapper.lockReservation(900L, null)).thenReturn(reservation("EXPIRED", today.plusDays(5), null));

        service.applyPaymentResult(900L, true);

        verify(mapper, never()).confirm(anyLong());
        verify(payments).requestRefund(OrderPaymentType.STAY, List.of(900L), RefundReason.ORDER_VOID);
    }

    @Test
    void 결제_화면_상태의_금액은_서버가_계산한_예약_총액이다() {
        when(mapper.findReservation(900L, MEMBER))
                .thenReturn(reservation("PENDING", today.plusDays(5), LocalDateTime.now(Policy.ZONE).plusMinutes(5)));

        assertThat(service.findOrder(MEMBER, 900L).amount()).isEqualTo(100000);
        assertThat(service.findOrder(MEMBER + 1, 900L)).isNull();
    }

    @Test
    void 확정_예약은_취소_기한이_지나면_취소할_수_없다() {
        LocalDate in = today.plusDays(Policy.STAY_CANCEL_DEADLINE_DAYS - 1L);
        when(mapper.lockReservation(900L, MEMBER)).thenReturn(reservation("CONFIRMED", in, null));

        assertThatThrownBy(() -> service.cancel(MEMBER, 900L))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).returnInventory(anyLong(), any(), anyInt());
        verify(mapper, never()).close(anyLong(), anyString(), any());
    }

    @Test
    void 재고_반환이_어긋나면_예외로_취소를_되돌린다() {
        LocalDate in = today.plusDays(5);
        when(mapper.lockReservation(900L, MEMBER)).thenReturn(reservation("PENDING", in, LocalDateTime.now(Policy.ZONE).plusMinutes(3)));
        when(mapper.findNights(900L)).thenReturn(List.of(new ReservationNight(ROOM, in, 1)));
        when(mapper.returnInventory(ROOM, in, 1)).thenReturn(0);

        assertThatThrownBy(() -> service.cancel(MEMBER, 900L)).isInstanceOf(IllegalStateException.class);
        verify(mapper, never()).close(anyLong(), anyString(), any());
    }

    @Test
    void 결제_시간이_지난_예약만_만료시킨다() {
        LocalDate in = today.plusDays(5);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);
        when(mapper.lockReservation(900L, null)).thenReturn(reservation("PENDING", in, now.plusSeconds(30)));
        assertThat(service.expire(900L, now)).isFalse();

        when(mapper.lockReservation(901L, null)).thenReturn(reservation("CONFIRMED", in, null));
        assertThat(service.expire(901L, now)).isFalse();
        verify(mapper, never()).returnInventory(anyLong(), any(), anyInt());

        StayReservation expired = reservation("PENDING", in, now.minusSeconds(1));
        expired.setStayReservationId(902L);
        when(mapper.lockReservation(902L, null)).thenReturn(expired);
        when(mapper.findNights(902L)).thenReturn(List.of(new ReservationNight(ROOM, in, 1)));
        when(mapper.returnInventory(ROOM, in, 1)).thenReturn(1);
        assertThat(service.expire(902L, now)).isTrue();
        verify(mapper).close(902L, "EXPIRED", now);
    }

    @Test
    void 결제가_진행_중이거나_승인된_예약은_만료하지_않는다() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);
        when(mapper.lockReservation(903L, null)).thenReturn(reservation("PENDING", today.plusDays(5), now.minusSeconds(1)));
        when(payments.isPaymentActive(OrderPaymentType.STAY, 903L)).thenReturn(true);

        assertThat(service.expire(903L, now)).isFalse();
        verify(mapper, never()).close(eq(903L), any(), any());
    }

    @Test
    void 결제_건너뛰기는_결제_시간_안의_결제_대기_예약만_확정한다() {
        LocalDate in = today.plusDays(5);
        when(mapper.lockReservation(900L, MEMBER))
                .thenReturn(reservation("PENDING", in, LocalDateTime.now(Policy.ZONE).minusSeconds(1)));
        assertThatThrownBy(() -> service.confirmWithoutPayment(MEMBER, 900L))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).confirm(anyLong());

        when(mapper.lockReservation(900L, MEMBER))
                .thenReturn(reservation("PENDING", in, LocalDateTime.now(Policy.ZONE).plusMinutes(5)));
        service.confirmWithoutPayment(MEMBER, 900L);
        verify(mapper).confirm(900L);
    }

    @Test
    void 리뷰는_체크아웃이_지난_확정_예약에_한_번만_쓴다() {
        ReviewRequest review = new ReviewRequest(5, "깨끗하고 공연장이 가까워요");
        when(mapper.lockReservation(900L, MEMBER)).thenReturn(reservation("CONFIRMED", today.minusDays(1), null));
        assertThatThrownBy(() -> service.review(MEMBER, 900L, review))
                .as("체크아웃 전(내일 체크아웃)")
                .isInstanceOf(StayException.class);

        when(mapper.lockReservation(900L, MEMBER)).thenReturn(reservation("CONFIRMED", today.minusDays(3), null));
        service.review(MEMBER, 900L, review);
        verify(mapper).insertReview(STAY, 900L, MEMBER, 5, "깨끗하고 공연장이 가까워요");
        verify(mapper).refreshRating(STAY);

        when(mapper.insertReview(anyLong(), anyLong(), anyLong(), anyInt(), anyString()))
                .thenThrow(new DuplicateKeyException("dup"));
        assertThatThrownBy(() -> service.review(MEMBER, 900L, review))
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void 내_예약_목록의_버튼_상태를_서버가_정한다() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);
        LocalDate past = now.toLocalDate().minusDays(3);
        var stayed = service.toMyReservation(row("CONFIRMED", past, past.plusDays(2), null, false), now);
        assertThat(stayed.canReview()).isTrue();
        assertThat(stayed.canCancel()).isFalse();
        assertThat(stayed.nights()).isEqualTo(2);

        LocalDate future = now.toLocalDate().plusDays(10);
        var pending = service.toMyReservation(row("PENDING", future, future.plusDays(1), now.plusMinutes(5), false), now);
        assertThat(pending.canPay()).isTrue();
        assertThat(pending.canCancel()).isTrue();
        assertThat(pending.canReview()).isFalse();

        var expired = service.toMyReservation(row("PENDING", future, future.plusDays(1), now.minusSeconds(1), false), now);
        assertThat(expired.canPay()).isFalse();
    }

    private static MyReservationRow row(String status, LocalDate in, LocalDate out, LocalDateTime expiresAt, boolean reviewed) {
        return new MyReservationRow(900L, STAY, "팝콘 스테이", null, "스탠다드", 1, in, out, 2, "홍길동", 100000,
                status, expiresAt, LocalDateTime.now(Policy.ZONE), reviewed, null);
    }

    private static void assertBad(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(StayException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
