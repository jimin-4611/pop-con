package com.popcon.orderpayment.service;

import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderPhase;
import com.popcon.orderpayment.dto.OrderPaymentDtos.OrderSnapshot;
import com.popcon.orderpayment.dto.OrderPaymentDtos.PayRequest;
import com.popcon.ticketing.dto.BookingDtos.PaymentResultMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [F][B-04][P] 후원·숙소 예약·입장권 결제: 본인 주문 확인, 결제 서버 호출 한 번, 결제 건너뛰기 스위치, 결과 메시지 분배 */
class OrderPaymentServiceTest {
    private static final long MEMBER = 7L;
    private static final long ORDER = 900L;
    private static final LocalDateTime LATER = LocalDateTime.now().plusYears(1);

    private PayableOrder funding;
    private OrderPaymentLedger ledger;
    private OrderPaymentGateway gateway;
    private ObjectProvider<OrderPaymentGateway> provider;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        funding = mock(PayableOrder.class);
        when(funding.type()).thenReturn(OrderPaymentType.FUNDING);
        when(funding.findOrder(MEMBER, ORDER)).thenReturn(new OrderSnapshot(OrderPhase.PENDING, "PENDING", 30000, LATER));
        ledger = mock(OrderPaymentLedger.class);
        gateway = mock(OrderPaymentGateway.class);
        provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(gateway);
    }

    private OrderPaymentService service(boolean skipAllowed) {
        return new OrderPaymentService(List.of(funding), ledger, provider, skipAllowed);
    }

    @Test
    void 다른_회원의_주문은_결제_서버를_부르지_않고_404() {
        assertThatThrownBy(() -> service(false).pay(OrderPaymentType.FUNDING, ORDER, 99L, new PayRequest(null, null, null)))
                .isInstanceOfSatisfying(OrderPaymentException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service(false).checkout(OrderPaymentType.FUNDING, ORDER, 99L))
                .isInstanceOf(OrderPaymentException.class);
        verify(gateway, never()).pay(any(), anyLong(), anyLong(), any());
        verify(gateway, never()).checkout(any(), anyLong(), anyLong());
    }

    @Test
    void 화면이_보낸_금액은_그대로_결제_서버에_넘기고_결제_서버가_주문_금액과_대조한다() {
        PayRequest toss = new PayRequest("tgen_pk", "popcon-F900-20261201120000", 30000);
        when(ledger.paymentStatus(OrderPaymentType.FUNDING, ORDER)).thenReturn(null, "REQUESTED");
        when(gateway.pay(OrderPaymentType.FUNDING, ORDER, MEMBER, toss)).thenReturn(true);

        assertThat(service(false).pay(OrderPaymentType.FUNDING, ORDER, MEMBER, toss).displayStatus()).isEqualTo("CONFIRMING");
        verify(gateway).pay(OrderPaymentType.FUNDING, ORDER, MEMBER, toss);
    }

    @Test
    void 이미_결제가_시작된_주문은_결제_서버를_다시_부르지_않는다() {
        when(ledger.paymentStatus(OrderPaymentType.FUNDING, ORDER)).thenReturn("UNKNOWN");

        assertThat(service(false).pay(OrderPaymentType.FUNDING, ORDER, MEMBER, new PayRequest(null, null, null))
                .displayStatus()).isEqualTo("CONFIRMING");
        verify(gateway, never()).pay(any(), anyLong(), anyLong(), any());
    }

    @Test
    void 결제_서버가_응답하지_않았고_결제_기록도_없으면_503() {
        when(gateway.pay(any(), anyLong(), anyLong(), any())).thenReturn(false);

        assertThatThrownBy(() -> service(false).pay(OrderPaymentType.FUNDING, ORDER, MEMBER, new PayRequest(null, null, null)))
                .isInstanceOfSatisfying(OrderPaymentException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void 결제_건너뛰기는_스위치가_꺼져_있으면_403이고_주문을_건드리지_않는다() {
        assertThatThrownBy(() -> service(false).skip(OrderPaymentType.FUNDING, ORDER, MEMBER))
                .isInstanceOfSatisfying(OrderPaymentException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(gateway, never()).skip(any(), anyLong(), anyLong());
        verify(funding, never()).confirmWithoutPayment(anyLong(), anyLong());
    }

    @Test
    void 결제_서버가_있으면_건너뛰기도_결제_서버가_승인으로_기록한다() {
        when(ledger.paymentStatus(OrderPaymentType.FUNDING, ORDER)).thenReturn(null, "APPROVED");
        when(gateway.skip(OrderPaymentType.FUNDING, ORDER, MEMBER)).thenReturn(true);

        service(true).skip(OrderPaymentType.FUNDING, ORDER, MEMBER);

        verify(gateway).skip(OrderPaymentType.FUNDING, ORDER, MEMBER);
        verify(funding, never()).confirmWithoutPayment(anyLong(), anyLong());
    }

    @Test
    void 결제_서버가_없는_환경에서는_결제를_막고_건너뛰기만_도메인이_바로_확정한다() {
        when(provider.getIfAvailable()).thenReturn(null);
        OrderPaymentService local = service(true);

        assertThat(local.mode().online()).isFalse();
        assertThatThrownBy(() -> local.checkout(OrderPaymentType.FUNDING, ORDER, MEMBER))
                .isInstanceOfSatisfying(OrderPaymentException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        local.skip(OrderPaymentType.FUNDING, ORDER, MEMBER);
        verify(funding).confirmWithoutPayment(MEMBER, ORDER);
    }

    @Test
    void 결제_결과_메시지는_주문_종류의_도메인으로_보낸다() {
        OrderPaymentService service = service(false);
        PaymentResultMessage approved = new PaymentResultMessage("FUNDING", ORDER, MEMBER, "APPROVED", 30000, "tid");
        PaymentResultMessage declined = new PaymentResultMessage("FUNDING", ORDER, MEMBER, "FAILED", 30000, null);

        assertThat(service.handles(approved)).isTrue();
        assertThat(service.handles(new PaymentResultMessage("RESERVATION", 1, MEMBER, "APPROVED", 1, null))).isFalse();
        service.applyPaymentResult(approved);
        service.applyPaymentResult(declined);

        verify(funding).applyPaymentResult(ORDER, true);
        verify(funding).applyPaymentResult(ORDER, false);
    }

    @Test
    void 화면_상태는_주문_단계와_결제_기록으로_정한다() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 12, 0);
        OrderSnapshot pending = new OrderSnapshot(OrderPhase.PENDING, "PENDING", 1000, now.plusMinutes(1));
        OrderSnapshot overdue = new OrderSnapshot(OrderPhase.PENDING, "PENDING", 1000, now);
        OrderSnapshot cancelled = new OrderSnapshot(OrderPhase.CANCELLED, "CANCELLED", 1000, null);

        assertThat(OrderPaymentService.displayStatus(pending, null, now)).isEqualTo("HOLDING");
        assertThat(OrderPaymentService.displayStatus(overdue, null, now)).isEqualTo("EXPIRED");
        // 결제가 진행 중이면 기한이 지나도 만료로 보지 않는다 (결과 메시지를 기다린다)
        assertThat(OrderPaymentService.displayStatus(overdue, "UNKNOWN", now)).isEqualTo("CONFIRMING");
        assertThat(OrderPaymentService.displayStatus(pending, "FAILED", now)).isEqualTo("FAILED");
        assertThat(OrderPaymentService.displayStatus(cancelled, "FAILED", now)).isEqualTo("FAILED");
        assertThat(OrderPaymentService.displayStatus(cancelled, "APPROVED", now)).isEqualTo("CANCELLED");
        assertThat(OrderPaymentService.displayStatus(new OrderSnapshot(OrderPhase.PAID, "PLEDGED", 1000, null), "APPROVED", now))
                .isEqualTo("CONFIRMED");
    }

    @Test
    void 결제_건너뛰기는_설정하지_않으면_꺼져_있고_좌석_예매와_같은_스위치로_켠다() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withBean(PayableOrder.class, () -> funding)
                .withBean(OrderPaymentLedger.class, () -> ledger)
                .withUserConfiguration(OrderPaymentService.class);

        runner.run(context -> assertThat(context.getBean(OrderPaymentService.class).mode().skipAllowed()).isFalse());
        runner.withPropertyValues("popcon.payment.allow-skip=true")
                .run(context -> assertThat(context.getBean(OrderPaymentService.class).mode().skipAllowed()).isTrue());
        // 결제 서버 연결(cluster 프로필의 OrderPaymentGateway)이 없으면 결제를 받지 않는다
        runner.run(context -> assertThat(context.getBean(OrderPaymentService.class).mode().online()).isFalse());
    }
}
