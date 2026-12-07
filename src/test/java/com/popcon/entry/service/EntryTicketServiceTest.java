package com.popcon.entry.service;

import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.common.constant.Policy;
import com.popcon.entry.dto.EntryInserts.NewEntryHold;
import com.popcon.entry.dto.EntryRows.Hold;
import com.popcon.entry.dto.EntryRows.SaleTarget;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.event.mapper.EventMapper;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P] 입장권 선점·확정·결제 결과 반영·포기·만료 (수량은 조건부 UPDATE 결과로만 판정) */
class EntryTicketServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final long MEMBER = 5L;
    private static final long TYPE = 30L;

    private EntryTicketMapper mapper;
    private NotificationService notifications;
    private OrderPaymentLedger payments;
    private EntryTicketService service;
    private BookingGuardRepository guard;

    static BookingGuardRepository allowAllHolds() {
        BookingGuardRepository guard = mock(BookingGuardRepository.class);
        when(guard.tryAcquireHoldRate(anyLong(), anyLong())).thenReturn(true);
        return guard;
    }

    /** AGENTS.md 8장: 선점 요청은 회원당 10초에 5회. 넘으면 수량을 건드리지 않고 429 */
    @Test
    void 선점_요청이_너무_잦으면_429이고_수량을_잡지_않는다() {
        when(guard.tryAcquireHoldRate(eq(MEMBER), anyLong())).thenReturn(false);

        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 1))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        verify(mapper, never()).increaseHeld(anyLong(), anyInt());
        verify(mapper, never()).lockMemberEmailVerified(anyLong());
    }

    @BeforeEach
    void setUp() {
        mapper = mock(EntryTicketMapper.class);
        notifications = mock(NotificationService.class);
        payments = mock(OrderPaymentLedger.class);
        guard = allowAllHolds();
        service = new EntryTicketService(mapper, mock(EventMapper.class), notifications, payments, CLOCK, guard);
        when(mapper.lockMemberEmailVerified(MEMBER)).thenReturn(true);
        doAnswer(inv -> {
            inv.<NewEntryHold>getArgument(0).setHoldId(900L);
            return 1;
        }).when(mapper).insertHold(any());
    }

    @Test
    void 선점하면_held_qty를_조건부로_올리고_5분짜리_선점을_만든다() {
        when(mapper.findSaleTarget(TYPE)).thenReturn(target(15000, 4, null, NOW.plusDays(3)));
        when(mapper.sumOwnedQty(MEMBER, 10L, 50L, NOW)).thenReturn(1);
        when(mapper.increaseHeld(TYPE, 2)).thenReturn(1);

        EntryTicketService.HoldView view = service.hold(MEMBER, TYPE, 2);

        assertThat(view.holdId()).isEqualTo(900L);
        assertThat(view.amount()).isEqualTo(30000);
        assertThat(view.confirmable()).isFalse(); // 유료 + 결제 건너뛰기 꺼짐
        ArgumentCaptor<NewEntryHold> hold = ArgumentCaptor.forClass(NewEntryHold.class);
        verify(mapper).insertHold(hold.capture());
        assertThat(hold.getValue().getUnitPrice()).isEqualTo(15000); // 가격은 서버 값
        assertThat(hold.getValue().getExpiresAt()).isEqualTo(NOW.plusMinutes(Policy.ENTRY_HOLD_MINUTES));
    }

    @Test
    void 남은_수량이_없으면_UPDATE_0건으로_409() {
        when(mapper.findSaleTarget(TYPE)).thenReturn(target(0, 4, null, NOW.plusDays(3)));
        when(mapper.increaseHeld(TYPE, 1)).thenReturn(0);

        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 1))
                .isInstanceOfSatisfying(EntryException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("남은 수량");
                });
        verify(mapper, never()).insertHold(any());
    }

    @Test
    void 회차당_보유_매수_한도를_넘으면_409() {
        when(mapper.findSaleTarget(TYPE)).thenReturn(target(0, 2, null, NOW.plusDays(3)));
        when(mapper.sumOwnedQty(eq(MEMBER), eq(10L), eq(50L), any())).thenReturn(1);

        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 2)).isInstanceOf(EntryException.class);
        verify(mapper, never()).increaseHeld(anyLong(), anyInt());
    }

    @Test
    void 주최자_본인_미인증_판매_전후는_막는다() {
        when(mapper.findSaleTarget(TYPE)).thenReturn(target(0, 4, MEMBER, NOW.plusDays(3)));
        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 1))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        when(mapper.findSaleTarget(TYPE)).thenReturn(target(0, 4, null, NOW.minusMinutes(1)));
        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 1)).hasMessageContaining("판매가 끝난");

        when(mapper.findSaleTarget(TYPE)).thenReturn(target(0, 4, null, NOW.plusDays(3)));
        when(mapper.lockMemberEmailVerified(MEMBER)).thenReturn(false);
        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 1)).hasMessageContaining("이메일 인증");

        assertThatThrownBy(() -> service.hold(MEMBER, TYPE, 5)).isInstanceOf(EntryException.class);
        verify(mapper, never()).increaseHeld(anyLong(), anyInt());
    }

    @Test
    void 무료_선점은_확정되면_held에서_sold로_옮기고_커밋_후_알린다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 0))
                .thenReturn(hold("CONFIRMED", 0));
        when(mapper.confirmHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.moveHeldToSold(TYPE, 2)).thenReturn(1);

        EntryTicketService.HoldView view = service.confirm(MEMBER, 900L);

        assertThat(view.status()).isEqualTo("CONFIRMED");
        verify(mapper).moveHeldToSold(TYPE, 2);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.BOOKING_CONFIRMED), anyString(),
                anyString(), eq("/popspot/index.html?event=10"));
    }

    @Test
    void 유료_선점은_결제로만_확정하고_결제_서버_없는_환경의_건너뛰기만_바로_확정한다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 15000));
        assertThatThrownBy(() -> service.confirm(MEMBER, 900L))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).confirmHold(anyLong(), anyLong(), any());

        when(mapper.confirmHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.moveHeldToSold(TYPE, 2)).thenReturn(1);
        service.confirmWithoutPayment(MEMBER, 900L);
        verify(mapper).moveHeldToSold(TYPE, 2);
    }

    @Test
    void 결제_승인은_held를_sold로_옮기고_같은_메시지가_다시_와도_한_번만_옮긴다() {
        when(mapper.lockHold(900L)).thenReturn(hold("HOLD", 15000), hold("CONFIRMED", 15000));
        when(mapper.markHoldPaid(900L, NOW)).thenReturn(1);
        when(mapper.moveHeldToSold(TYPE, 2)).thenReturn(1);

        service.applyPaymentResult(900L, true);
        service.applyPaymentResult(900L, true);

        verify(mapper).markHoldPaid(900L, NOW);
        verify(mapper).moveHeldToSold(TYPE, 2);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.BOOKING_CONFIRMED), anyString(),
                anyString(), eq("/popspot/index.html?event=10"));
        verify(payments, never()).requestRefund(any(), any(), any());
    }

    @Test
    void 결제_거절은_선점을_반환하고_held_qty를_돌려준다() {
        when(mapper.lockHold(900L)).thenReturn(hold("HOLD", 15000));
        when(mapper.releaseHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.decreaseHeld(TYPE, 2)).thenReturn(1);

        service.applyPaymentResult(900L, false);

        verify(mapper).decreaseHeld(TYPE, 2);
        verify(mapper, never()).moveHeldToSold(anyLong(), anyInt());

        // 이미 반환된 선점에 거절이 다시 오면 수량을 또 돌려주지 않는다
        when(mapper.releaseHold(900L, MEMBER, NOW)).thenReturn(0);
        service.applyPaymentResult(900L, false);
        verify(mapper).decreaseHeld(TYPE, 2);
    }

    @Test
    void 승인됐는데_선점이_이미_끝났으면_환불을_남긴다() {
        when(mapper.lockHold(900L)).thenReturn(hold("EXPIRED", 15000));

        service.applyPaymentResult(900L, true);

        verify(mapper, never()).moveHeldToSold(anyLong(), anyInt());
        verify(payments).requestRefund(OrderPaymentType.ENTRY, List.of(900L), RefundReason.ORDER_VOID);
    }

    @Test
    void 결제가_진행_중인_선점은_포기하거나_만료하지_않는다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 15000));
        when(mapper.lockHold(900L)).thenReturn(hold("HOLD", 15000));
        when(payments.isPaymentActive(OrderPaymentType.ENTRY, 900L)).thenReturn(true);

        assertThatThrownBy(() -> service.release(MEMBER, 900L)).hasMessageContaining("결제를 처리하고 있어요");
        assertThat(service.expire(900L, TYPE, 2)).isFalse();
        verify(mapper, never()).releaseHold(anyLong(), anyLong(), any());
        verify(mapper, never()).expireHold(anyLong(), any());
        verify(mapper, never()).decreaseHeld(anyLong(), anyInt());
    }

    @Test
    void 결제_화면_상태의_금액은_매수_곱하기_구매_당시_가격이다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 15000));

        assertThat(service.findOrder(MEMBER, 900L).amount()).isEqualTo(30000);
        assertThat(service.findOrder(77L, 900L)).isNull();
    }

    @Test
    void 만료된_선점은_확정할_수_없고_남의_선점은_보이지_않는다() {
        when(mapper.findHold(900L)).thenReturn(hold("EXPIRED", 0));
        assertThatThrownBy(() -> service.confirm(MEMBER, 900L)).hasMessageContaining("선점 시간");

        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 0));
        assertThatThrownBy(() -> service.confirm(77L, 900L))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void 포기와_만료는_상태를_먼저_바꾼_경우에만_수량을_되돌린다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 0));
        when(mapper.lockHold(900L)).thenReturn(hold("HOLD", 0));
        when(mapper.releaseHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.decreaseHeld(TYPE, 2)).thenReturn(1);
        service.release(MEMBER, 900L);
        verify(mapper).decreaseHeld(TYPE, 2);

        when(mapper.lockHold(901L)).thenReturn(hold("CONFIRMED", 0));
        when(mapper.expireHold(901L, NOW)).thenReturn(0); // 그새 확정됨
        assertThat(service.expire(901L, TYPE, 2)).isFalse();

        when(mapper.lockHold(902L)).thenReturn(hold("HOLD", 0));
        when(mapper.expireHold(902L, NOW)).thenReturn(1);
        assertThat(service.expire(902L, TYPE, 2)).isTrue();
    }

    /** 공통 규칙 3: 남은 수량이 0이어도 선점 중인 수량이 있으면 매진이 아니라 결제 진행 중 */
    @Test
    void 선점만_남은_권종은_매진이_아니라_결제_진행_중이다() {
        assertThat(EntryTicketService.state("ON_SALE", 0, 3, null, null, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.PAYMENT_PENDING);
        assertThat(EntryTicketService.state("ON_SALE", 0, 0, null, null, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.SOLD_OUT);
        assertThat(EntryTicketService.state("ON_SALE", 2, 3, null, null, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.ON_SALE);
        // 판매가 끝났으면 선점이 남아 있어도 판매 종료
        assertThat(EntryTicketService.state("ON_SALE", 0, 3, null, NOW, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.CLOSED);
    }

    /** 확정·취소된 구매는 선점 해제(DELETE)로 풀 수 없다. 이미 풀린 선점은 같은 요청을 다시 보내도 그대로 성공 */
    @Test
    void 확정되거나_취소된_구매는_선택_취소하면_409이고_풀린_선점은_그대로_성공한다() {
        when(mapper.findHold(900L)).thenReturn(hold("CONFIRMED", 15000));
        when(mapper.lockHold(900L)).thenReturn(hold("CONFIRMED", 15000));
        assertThatThrownBy(() -> service.release(MEMBER, 900L))
                .isInstanceOfSatisfying(EntryException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        when(mapper.lockHold(900L)).thenReturn(hold("CANCELLED", 15000));
        assertThatThrownBy(() -> service.release(MEMBER, 900L))
                .isInstanceOfSatisfying(EntryException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        when(mapper.lockHold(900L)).thenReturn(hold("RELEASED", 15000));
        service.release(MEMBER, 900L); // releaseHold가 0건이면 수량을 건드리지 않는다

        verify(mapper, never()).decreaseHeld(anyLong(), anyInt());
    }

    @Test
    void 판매_상태_판정() {
        assertThat(EntryTicketService.state("ON_SALE", 3, NOW.minusDays(1), NOW.plusDays(1), "SCHEDULED", NOW))
                .isEqualTo(EntryTicketService.SaleState.ON_SALE);
        assertThat(EntryTicketService.state("ON_SALE", 0, null, null, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.SOLD_OUT);
        assertThat(EntryTicketService.state("ON_SALE", 3, NOW.plusMinutes(1), null, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.NOT_OPEN);
        assertThat(EntryTicketService.state("ON_SALE", 3, null, NOW, null, NOW))
                .isEqualTo(EntryTicketService.SaleState.CLOSED);
        assertThat(EntryTicketService.state("ON_SALE", 3, null, null, "CANCELLED", NOW))
                .isEqualTo(EntryTicketService.SaleState.STOPPED);
        // 회차 시작이 판매 종료보다 빠르면 회차 시작에 마감
        assertThat(EntryTicketService.closesAt(null, NOW.plusDays(5), NOW.plusDays(1))).isEqualTo(NOW.plusDays(1));
    }

    private static SaleTarget target(int price, int maxPerMember, Long owner, LocalDateTime scheduleStarts) {
        return new SaleTarget(TYPE, 10L, 50L, "일반", price, maxPerMember, "ON_SALE", null, null, "팝업",
                "APPROVED", "ENTRY", owner, NOW.minusDays(1), NOW.plusDays(10), scheduleStarts, "SCHEDULED");
    }

    private static Hold hold(String status, int unitPrice) {
        return hold(status, unitPrice, NOW.plusDays(3), null, null);
    }

    private static Hold hold(String status, int unitPrice, LocalDateTime admissionStartsAt, Integer paidAmount,
                             String refundStatus) {
        return new Hold(900L, TYPE, MEMBER, 2, unitPrice, status, NOW.plusMinutes(3), null, 10L, "팝업", "일반",
                admissionStartsAt, NOW.minusMinutes(2), admissionStartsAt, paidAmount, refundStatus);
    }

    @Test
    void 결제한_확정_구매를_취소하면_sold를_돌려주고_CANCEL_환불을_남기고_커밋_후_알린다() {
        when(mapper.findHold(900L)).thenReturn(hold("CONFIRMED", 15000, NOW.plusDays(3), 30000, null),
                hold("CANCELLED", 15000, NOW.plusDays(3), 30000, "REQUESTED"));
        when(mapper.lockHold(900L)).thenReturn(hold("CONFIRMED", 15000, NOW.plusDays(3), 30000, null));
        when(mapper.cancelConfirmed(eq(900L), eq(MEMBER), any())).thenReturn(1);
        when(mapper.returnSold(TYPE, 2)).thenReturn(1);
        when(payments.requestRefund(OrderPaymentType.ENTRY, List.of(900L), RefundReason.CANCEL)).thenReturn(1);

        EntryTicketService.HoldView view = service.cancel(MEMBER, 900L);

        assertThat(view.status()).isEqualTo("CANCELLED");
        assertThat(view.refundAmount()).isEqualTo(30000);
        assertThat(view.refundStatus()).isEqualTo("REQUESTED");
        assertThat(view.cancellable()).isFalse();
        verify(mapper).returnSold(TYPE, 2);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.BOOKING_CANCELLED), anyString(),
                body.capture(), eq(EntryTicketService.MY_PURCHASES_LINK));
        assertThat(body.getValue()).contains("30,000원은 환불");
    }

    @Test
    void 무료_구매_취소는_환불_요청을_남기지_않는다() {
        when(mapper.findHold(900L)).thenReturn(hold("CONFIRMED", 0));
        when(mapper.lockHold(900L)).thenReturn(hold("CONFIRMED", 0));
        when(mapper.cancelConfirmed(eq(900L), eq(MEMBER), any())).thenReturn(1);
        when(mapper.returnSold(TYPE, 2)).thenReturn(1);

        service.cancel(MEMBER, 900L);

        verify(payments, never()).requestRefund(any(), any(), any());
        verify(mapper).returnSold(TYPE, 2);
    }

    @Test
    void 입장_24시간_전이_지났거나_확정이_아니거나_이미_취소했으면_수량을_건드리지_않는다() {
        LocalDateTime tooLate = NOW.plusHours(Policy.CANCEL_DEADLINE_HOURS);
        when(mapper.findHold(900L)).thenReturn(hold("CONFIRMED", 0, tooLate, null, null));
        when(mapper.lockHold(900L)).thenReturn(hold("CONFIRMED", 0, tooLate, null, null));
        assertThatThrownBy(() -> service.cancel(MEMBER, 900L)).hasMessageContaining("시간 전까지만");

        when(mapper.lockHold(900L)).thenReturn(hold("HOLD", 0));
        assertThatThrownBy(() -> service.cancel(MEMBER, 900L)).hasMessageContaining("확정된 입장권만");

        when(mapper.lockHold(900L)).thenReturn(hold("CANCELLED", 0));
        assertThatThrownBy(() -> service.cancel(MEMBER, 900L))
                .isInstanceOfSatisfying(EntryException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("이미 취소");
                });

        verify(mapper, never()).cancelConfirmed(anyLong(), anyLong(), any());
        verify(mapper, never()).returnSold(anyLong(), anyInt());
    }

    @Test
    void 남의_구매는_404이고_잠그지_않는다() {
        when(mapper.findHold(900L)).thenReturn(hold("CONFIRMED", 0));
        assertThatThrownBy(() -> service.cancel(MEMBER + 1, 900L))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(mapper, never()).lockHold(anyLong());
    }

    @Test
    void 내_구매_목록은_기한_전_확정_구매만_취소할_수_있다고_보여_준다() {
        when(mapper.findMyHolds(MEMBER, 50)).thenReturn(List.of(
                hold("CONFIRMED", 15000, NOW.plusDays(3), 30000, null),
                hold("CONFIRMED", 15000, NOW.plusHours(Policy.CANCEL_DEADLINE_HOURS - 1), null, null),
                hold("HOLD", 15000)));

        List<EntryTicketService.HoldView> mine = service.myHolds(MEMBER);

        assertThat(mine).extracting(EntryTicketService.HoldView::cancellable).containsExactly(true, false, false);
        assertThat(mine.get(0).refundAmount()).isEqualTo(30000);
        assertThat(mine.get(1).refundAmount()).isZero(); // 결제 없이 확정(테스트)이면 돌려줄 돈이 없다
        assertThat(mine.get(0).cancelDeadline().toLocalDateTime())
                .isEqualTo(NOW.plusDays(3).minusHours(Policy.CANCEL_DEADLINE_HOURS));
        assertThat(mine.get(2).cancelDeadline()).isNull();
    }
}
