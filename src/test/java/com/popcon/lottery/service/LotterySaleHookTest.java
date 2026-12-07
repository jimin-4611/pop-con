package com.popcon.lottery.service;

import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.mapper.WaitlistMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** [L] 추첨 회차의 선착순 좌석 선점 차단 안내 (공통 규칙 6) */
class LotterySaleHookTest {

    private static final long EVENT = 21L;
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 12, 0);

    private final LotteryMapper mapper = mock(LotteryMapper.class);
    private final LotterySaleHook hook = new LotterySaleHook(mapper, mock(WaitlistMapper.class), mock(LotteryWinService.class));

    private void givenLottery(String status) {
        when(mapper.findByEvent(EVENT)).thenReturn(new LotteryRow(3L, EVENT, NOW.minusDays(3), NOW.minusDays(1),
                NOW.minusHours(1), 2, status, null));
    }

    @Test
    void 추첨_전에는_응모하라고_안내한다() {
        givenLottery("OPEN");

        assertThatThrownBy(() -> hook.beforeDirectHold(EVENT, 5L))
                .isInstanceOf(BookingException.class).hasMessageContaining("추첨에 응모해 주세요");
    }

    @Test
    void 추첨이_끝났으면_응모를_권하지_않고_끝났다고_안내한다() {
        for (String status : new String[] {"DRAWN", "COMPLETED"}) {
            givenLottery(status);

            assertThatThrownBy(() -> hook.beforeDirectHold(EVENT, 5L))
                    .isInstanceOf(BookingException.class)
                    .hasMessageContaining("추첨이 끝난 행사예요")
                    .hasMessageNotContaining("응모해 주세요");
        }
    }

    @Test
    void 추첨이_없거나_취소됐으면_막지_않는다() {
        assertThatCode(() -> hook.beforeDirectHold(EVENT, 5L)).doesNotThrowAnyException();
        givenLottery("CANCELLED");
        assertThatCode(() -> hook.beforeDirectHold(EVENT, 5L)).doesNotThrowAnyException();
    }
}
