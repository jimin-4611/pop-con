package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.dto.LotteryDtos.LotteryForm;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.ManageRow;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.service.BookingException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [L-01] 추첨 설정 단위 테스트 (소유자 검증, 판매된 좌석, 응모 뒤 변경 금지) */
class LotteryManageServiceTest {
    private static final long TICKETING = 1L;
    private static final long EVENT = 7L;
    private static final long OWNER = 99L;

    private LotteryMapper mapper;
    private LotteryManageService service;
    private final LocalDateTime now = LocalDateTime.now(Policy.ZONE);
    private LotteryForm form;

    @BeforeEach
    void setUp() {
        mapper = mock(LotteryMapper.class);
        service = new LotteryManageService(mapper, mock(NotificationService.class));
        when(mapper.findManageRow(TICKETING)).thenReturn(new ManageRow(TICKETING, EVENT, "콘서트", "APPROVED",
                now.plusDays(1), now.plusDays(5), now.plusDays(10), 4, OWNER, null, null, null, null, null, null, 0));
        when(mapper.findLayoutId(TICKETING)).thenReturn(9L);
        form = new LotteryForm(now.plusHours(1), now.plusDays(2), now.plusDays(2).plusHours(1), 2);
    }

    @Test
    void 관계자는_자기_행사에만_추첨을_설정한다() {
        assertThatThrownBy(() -> service.save(12345L, TICKETING, form)).isInstanceOf(BookingException.class)
                .hasMessageContaining("찾을 수 없어요");
        verify(mapper, never()).insertLottery(any());
    }

    @Test
    void 자기_행사면_추첨을_만든다_관리자도_만들_수_있다() {
        service.save(OWNER, TICKETING, form);
        service.save(null, TICKETING, form);
        verify(mapper, org.mockito.Mockito.times(2)).insertLottery(any());
    }

    @Test
    void 이미_판매된_좌석이_있으면_추첨으로_바꿀_수_없다() {
        when(mapper.countNonAvailableSeats(9L)).thenReturn(1);
        assertThatThrownBy(() -> service.save(OWNER, TICKETING, form)).isInstanceOf(BookingException.class)
                .hasMessageContaining("이미 예매");
    }

    @Test
    void 진행_중인_그룹_예매가_있으면_추첨으로_바꿀_수_없다() {
        // 공통 규칙 6 (GRP-1): 추첨 회차는 그룹 예매를 쓰지 않는다. OPEN 그룹은 아직 좌석이 없어 좌석 확인으로는 못 거른다
        when(mapper.countActiveGroupBookings(EVENT)).thenReturn(1);

        assertThatThrownBy(() -> service.save(OWNER, TICKETING, form)).isInstanceOf(BookingException.class)
                .hasMessageContaining("그룹 예매");
        verify(mapper, never()).insertLottery(any());
    }

    @Test
    void 취소했던_추첨을_다시_켤_때도_진행_중인_그룹_예매를_본다() {
        LotteryRow lottery = new LotteryRow(3L, EVENT, now.minusHours(1), now.plusDays(1), now.plusDays(1), 2, "CANCELLED", null);
        when(mapper.findByEvent(EVENT)).thenReturn(lottery);
        when(mapper.lockLottery(3L)).thenReturn(lottery);
        when(mapper.countActiveGroupBookings(EVENT)).thenReturn(2);

        assertThatThrownBy(() -> service.save(OWNER, TICKETING, form)).isInstanceOf(BookingException.class)
                .hasMessageContaining("그룹 예매");
        verify(mapper, never()).updateSchedule(anyLong(), any(), any(), any(), anyInt());
    }

    @Test
    void 응모가_들어온_뒤에는_일정을_바꿀_수_없다() {
        LotteryRow lottery = new LotteryRow(3L, EVENT, now.minusHours(1), now.plusDays(1), now.plusDays(1), 2, "READY", null);
        when(mapper.findByEvent(EVENT)).thenReturn(lottery);
        when(mapper.lockLottery(3L)).thenReturn(lottery);
        when(mapper.countEntries(3L)).thenReturn(5);

        assertThatThrownBy(() -> service.save(OWNER, TICKETING, form)).isInstanceOf(BookingException.class)
                .hasMessageContaining("응모가 들어와");
        verify(mapper, never()).updateSchedule(anyLong(), any(), any(), any(), anyInt());
    }

    @Test
    void 추첨_전이면_취소하고_응모도_취소한다() {
        LotteryRow lottery = new LotteryRow(3L, EVENT, now.minusHours(1), now.plusDays(1), now.plusDays(1), 2, "READY", null);
        when(mapper.findByEvent(EVENT)).thenReturn(lottery);
        when(mapper.lockLottery(3L)).thenReturn(lottery);
        when(mapper.cancelLottery(3L)).thenReturn(1);
        when(mapper.findAppliedMemberIds(3L)).thenReturn(List.of(101L, 102L));

        service.cancel(OWNER, TICKETING);

        verify(mapper).cancelAppliedEntries(eq(3L));
    }
}
