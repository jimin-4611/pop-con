package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.dto.WaitlistDtos.JoinRequest;
import com.popcon.waitlist.dto.WaitlistDtos.WaitlistStatus;
import com.popcon.waitlist.mapper.WaitlistMapper;
import com.popcon.waitlist.mapper.WaitlistMapper.MemberGate;
import com.popcon.waitlist.mapper.WaitlistMapper.NewWaitlist;
import com.popcon.waitlist.mapper.WaitlistMapper.SaleTicketing;
import com.popcon.waitlist.mapper.WaitlistMapper.TierCount;
import com.popcon.waitlist.mapper.WaitlistMapper.WaitlistRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [W-01] 대기 신청 단위 테스트 */
class WaitlistServiceTest {
    private static final long TICKETING = 1L;
    private static final long EVENT = 7L;
    private static final long LAYOUT = 9L;
    private static final long MEMBER = 100L;
    private static final long OWNER = 99L;

    private WaitlistMapper mapper;
    private TicketingBookingMapper bookingMapper;
    private MemberHoldingCounter holdingCounter;
    private WaitlistService service;

    @BeforeEach
    void setUp() {
        mapper = mock(WaitlistMapper.class);
        bookingMapper = mock(TicketingBookingMapper.class);
        holdingCounter = mock(MemberHoldingCounter.class);
        service = new WaitlistService(mapper, bookingMapper, holdingCounter);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        when(mapper.findTicketing(TICKETING)).thenReturn(new SaleTicketing(TICKETING, EVENT, LAYOUT, "뮤지컬",
                "APPROVED", now.minusDays(1), now.plusDays(1), 4, OWNER, now.plusDays(10), 2));
        when(mapper.findMemberGate(MEMBER)).thenReturn(new MemberGate(MEMBER, "ACTIVE", true, null));
        when(mapper.findTierCounts(LAYOUT)).thenReturn(List.of(new TierCount(50000, 10, 0, 0, 1),
                new TierCount(30000, 10, 0, 2, 0)));
        doAnswer(invocation -> {
            ((NewWaitlist) invocation.getArgument(0)).waitlistId = 55L;
            return 1;
        }).when(mapper).insertWaitlist(any());
        when(mapper.findById(55L)).thenReturn(new WaitlistRow(55L, EVENT, MEMBER, 2, "WAITING", now));
    }

    @Test
    void 매진된_등급에_한도_안에서_대기_신청한다() {
        when(holdingCounter.count(EVENT, MEMBER)).thenReturn(2);

        var view = service.join(TICKETING, MEMBER, new JoinRequest(2, List.of(50000)));

        assertThat(view.waitlistId()).isEqualTo(55L);
        assertThat(view.roundNo()).isEqualTo(2); // [P][T] 신청 직후 응답에도 회차 번호
        verify(bookingMapper).lockMember(MEMBER);
        verify(mapper).insertGrades(55L, List.of(50000));
    }

    @Test
    void 선점_중인_좌석이_있는_등급은_결제_진행_중이라_받지_않는다() {
        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, List.of(30000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("결제 진행 중 2석");
        verify(mapper, never()).insertWaitlist(any());
    }

    @Test
    void 한도에서_보유_매수를_뺀_만큼만_신청할_수_있다() {
        when(holdingCounter.count(EVENT, MEMBER)).thenReturn(3);

        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(2, List.of(50000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("최대 1매");
    }

    @Test
    void 자기_행사에는_신청할_수_없다() {
        when(mapper.findMemberGate(OWNER)).thenReturn(new MemberGate(OWNER, "ACTIVE", true, null));
        assertThatThrownBy(() -> service.join(TICKETING, OWNER, new JoinRequest(1, List.of(50000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("자기 행사");
    }

    @Test
    void 구매권_만료_제재_중이면_신청할_수_없다() {
        when(mapper.findMemberGate(MEMBER)).thenReturn(new MemberGate(MEMBER, "ACTIVE", true,
                LocalDateTime.now(Policy.ZONE).plusDays(3)));
        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, List.of(50000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("제한");
    }

    @Test
    void 추첨_회차는_추첨이_끝나기_전에는_신청할_수_없다() {
        when(mapper.findLotteryStatus(EVENT)).thenReturn("READY");
        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, List.of(50000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("추첨");
    }

    @Test
    void 동시에_두_번_신청하면_한_건만_남는다() {
        doThrow(new DuplicateKeyException("uk_waitlist_member_active_event")).when(mapper).insertWaitlist(any());
        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, List.of(50000))))
                .isInstanceOf(BookingException.class).hasMessageContaining("이미");
        verify(mapper, never()).insertGrades(anyLong(), anyList());
    }

    @Test
    void 없는_등급은_거절한다() {
        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, List.of(12345))))
                .isInstanceOf(BookingException.class)
                .satisfies(e -> assertThat(((BookingException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void 등급_목록에_null이_있으면_400으로_거절한다() {
        // WL-3: 정렬에서 NPE(500)가 나지 않게 정렬 전에 거른다. JSON 배열의 null은 ArrayList로 들어온다
        List<Integer> prices = new java.util.ArrayList<>(java.util.Arrays.asList(50000, null));

        assertThatThrownBy(() -> service.join(TICKETING, MEMBER, new JoinRequest(1, prices)))
                .isInstanceOfSatisfying(BookingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(mapper, never()).insertWaitlist(any());
    }

    @Test
    void 상태_조회는_매진된_등급만으로_신청_가능_여부를_판단한다() {
        WaitlistStatus status = service.status(TICKETING, MEMBER);
        assertThat(status.joinable()).isTrue();
        assertThat(status.maxQty()).isEqualTo(4);
        assertThat(status.tiers()).extracting(t -> t.soldOut()).containsExactly(true, false);

        WaitlistStatus guest = service.status(TICKETING, null);
        assertThat(guest.joinable()).isFalse();
        assertThat(guest.blockReason()).contains("로그인");
    }

    @Test
    void 구매권을_받은_대기는_취소_대신_포기로_끝낸다() {
        when(mapper.findById(56L)).thenReturn(new WaitlistRow(56L, EVENT, MEMBER, 1, "OFFERED", LocalDateTime.now(Policy.ZONE)));
        assertThatThrownBy(() -> service.cancel(MEMBER, 56L)).isInstanceOf(BookingException.class)
                .hasMessageContaining("구매권");
        verify(mapper, never()).cancelWaiting(eq(56L), anyLong(), any());
    }
}
