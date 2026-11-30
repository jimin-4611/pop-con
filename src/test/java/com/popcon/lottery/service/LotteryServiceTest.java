package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.dto.LotteryDtos.EntryRequest;
import com.popcon.lottery.dto.LotteryDtos.LotteryInfo;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.EntryRow;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.NewEntry;
import com.popcon.lottery.mapper.LotteryMapper.PriceCount;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.MemberGate;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.service.MemberHoldingCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.dao.DuplicateKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [L-01][L-02] 추첨 안내·응모 단위 테스트 */
class LotteryServiceTest {
    private static final long TICKETING = 1L;
    private static final long EVENT = 7L;
    private static final long LAYOUT = 9L;
    private static final long LOTTERY = 3L;
    private static final long MEMBER = 100L;

    private LotteryMapper mapper;
    private WaitlistMapper saleMapper;
    private TicketingBookingMapper bookingMapper;
    private MemberHoldingCounter holdingCounter;
    private LotteryService service;
    private final LocalDateTime now = LocalDateTime.now(Policy.ZONE);

    @BeforeEach
    void setUp() {
        mapper = mock(LotteryMapper.class);
        saleMapper = mock(WaitlistMapper.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        holdingCounter = mock(MemberHoldingCounter.class);
        service = new LotteryService(mapper, saleMapper, bookingMapper, holdingCounter);
        when(saleMapper.findTicketing(TICKETING)).thenReturn(new SaleTicketing(TICKETING, EVENT, LAYOUT, "콘서트",
                "APPROVED", now.minusDays(1), now.plusDays(3), 4, 99L, now.plusDays(10), 2));
        when(saleMapper.findMemberGate(MEMBER)).thenReturn(new MemberGate(MEMBER, "ACTIVE", true, null));
        when(mapper.findPriceCounts(LAYOUT)).thenReturn(List.of(new PriceCount(90000, 10), new PriceCount(50000, 20)));
        openLottery(now.minusHours(1), now.plusHours(1));
        doAnswer(invocation -> {
            ((NewEntry) invocation.getArgument(0)).entryId = 77L;
            return 1;
        }).when(mapper).insertEntry(any());
        when(mapper.findEntry(77L)).thenReturn(new EntryRow(77L, LOTTERY, MEMBER, 2, "APPLIED", null, null, now));
    }

    private void openLottery(LocalDateTime opens, LocalDateTime closes) {
        LotteryRow lottery = new LotteryRow(LOTTERY, EVENT, opens, closes, closes.plusHours(1), 2, "READY", null);
        when(mapper.findByEvent(EVENT)).thenReturn(lottery);
        when(mapper.lockLotteryShared(LOTTERY)).thenReturn(lottery);
    }

    @Test
    void 응모_기간에_희망_등급을_순위대로_골라_응모한다() {
        var entry = service.enter(TICKETING, MEMBER, new EntryRequest(2, List.of(90000, 50000)));

        assertThat(entry.entryId()).isEqualTo(77L);
        assertThat(entry.roundNo()).isEqualTo(2); // [P][T] 응모 직후 응답에도 회차 번호
        InOrder order = inOrder(bookingMapper, mapper);
        order.verify(bookingMapper).lockMember(MEMBER);
        order.verify(mapper).lockLotteryShared(LOTTERY);
        order.verify(mapper).insertEntryGrades(77L, List.of(90000, 50000));
    }

    @Test
    void 응모_매수는_추첨의_최대_매수를_넘을_수_없다() {
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(3, List.of(90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("1~2매");
    }

    @Test
    void 응모_기간이_아니면_응모할_수_없다() {
        openLottery(now.plusHours(1), now.plusHours(2));
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(1, List.of(90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("응모 기간");
        verify(mapper, never()).insertEntry(any());
    }

    @Test
    void 보유_매수를_더해_한도를_넘으면_응모할_수_없다() {
        when(holdingCounter.count(EVENT, MEMBER)).thenReturn(3);
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(2, List.of(90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("최대 1매");
    }

    @Test
    void 이메일_인증_전에는_응모할_수_없다() {
        when(saleMapper.findMemberGate(MEMBER)).thenReturn(new MemberGate(MEMBER, "ACTIVE", false, null));
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(1, List.of(90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("이메일 인증");
    }

    @Test
    void 같은_등급을_두_번_고르거나_등급을_안_고르면_거절한다() {
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(1, List.of(90000, 90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("두 번");
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(1, List.of())))
                .isInstanceOf(BookingException.class).hasMessageContaining("하나 이상");
    }

    @Test
    void 동시에_두_번_응모하면_한_건만_남는다() {
        doThrow(new DuplicateKeyException("uk_lottery_entry_member_active")).when(mapper).insertEntry(any());
        assertThatThrownBy(() -> service.enter(TICKETING, MEMBER, new EntryRequest(1, List.of(90000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("이미 응모");
    }

    @Test
    void 추첨_판매가_아니면_안내에_lottery_false() {
        when(mapper.findByEvent(EVENT)).thenReturn(null);
        LotteryInfo info = service.info(TICKETING, null);
        assertThat(info.lottery()).isFalse();
    }

    @Test
    void 비회원도_추첨_안내를_본다() {
        LotteryInfo info = service.info(TICKETING, null);
        assertThat(info.lottery()).isTrue();
        assertThat(info.phase()).isEqualTo("OPEN");
        assertThat(info.enterable()).isFalse();
        assertThat(info.blockReason()).contains("로그인");
        assertThat(info.tiers()).hasSize(2);
    }
}
