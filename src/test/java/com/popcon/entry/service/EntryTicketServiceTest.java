package com.popcon.entry.service;

import com.popcon.common.constant.Policy;
import com.popcon.entry.dto.EntryInserts.NewEntryHold;
import com.popcon.entry.dto.EntryRows.Hold;
import com.popcon.entry.dto.EntryRows.SaleTarget;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.event.mapper.EventMapper;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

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

/** [P] 입장권 선점·확정·포기·만료 (수량은 조건부 UPDATE 결과로만 판정) */
class EntryTicketServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final long MEMBER = 5L;
    private static final long TYPE = 30L;

    private EntryTicketMapper mapper;
    private NotificationService notifications;
    private EntryTicketService service;

    @BeforeEach
    void setUp() {
        mapper = mock(EntryTicketMapper.class);
        notifications = mock(NotificationService.class);
        service = new EntryTicketService(mapper, mock(EventMapper.class), notifications, false, CLOCK);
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
    void 유료_선점은_결제_연동_전이라_확정하지_않는다() {
        when(mapper.findHold(900L)).thenReturn(hold("HOLD", 15000));
        assertThatThrownBy(() -> service.confirm(MEMBER, 900L))
                .isInstanceOfSatisfying(EntryException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(mapper, never()).confirmHold(anyLong(), anyLong(), any());

        // 테스트 환경 결제 건너뛰기가 켜져 있으면 확정한다
        EntryTicketService skip = new EntryTicketService(mapper, mock(EventMapper.class), notifications, true, CLOCK);
        when(mapper.confirmHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.moveHeldToSold(TYPE, 2)).thenReturn(1);
        skip.confirm(MEMBER, 900L);
        verify(mapper).moveHeldToSold(TYPE, 2);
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
        when(mapper.releaseHold(900L, MEMBER, NOW)).thenReturn(1);
        when(mapper.decreaseHeld(TYPE, 2)).thenReturn(1);
        service.release(MEMBER, 900L);
        verify(mapper).decreaseHeld(TYPE, 2);

        when(mapper.expireHold(901L, NOW)).thenReturn(0); // 그새 확정됨
        assertThat(service.expire(901L, TYPE, 2)).isFalse();

        when(mapper.expireHold(902L, NOW)).thenReturn(1);
        assertThat(service.expire(902L, TYPE, 2)).isTrue();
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
        return new Hold(900L, TYPE, MEMBER, 2, unitPrice, status, NOW.plusMinutes(3), null, 10L, "팝업", "일반",
                NOW.plusDays(3), NOW.minusMinutes(2));
    }
}
