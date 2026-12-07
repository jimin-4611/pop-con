package com.popcon.event.service;

import com.popcon.event.dto.EventCard;
import com.popcon.event.mapper.WishlistMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [C-07] 행사 찜: 찜 행이 실제로 바뀌었을 때만 event.wish_count를 ±1 한다 */
class WishlistServiceTest {

    private static final long MEMBER = 5L;
    private static final long EVENT = 10L;

    private WishlistMapper mapper;
    private WishlistService service;

    @BeforeEach
    void setUp() {
        mapper = mock(WishlistMapper.class);
        service = new WishlistService(mapper);
        EventCard card = new EventCard();
        card.setEventId(EVENT);
        card.setTitle("행사");
        card.setStartDate(LocalDate.of(2026, 12, 1));
        card.setEndDate(LocalDate.of(2026, 12, 31));
        when(mapper.findById(EVENT)).thenReturn(card);
    }

    @Test
    void 새로_찜했을_때만_찜_수를_올린다() {
        when(mapper.insert(MEMBER, EVENT)).thenReturn(1, 0).thenThrow(new DuplicateKeyException("dup"));

        service.add(MEMBER, EVENT);
        service.add(MEMBER, EVENT);
        service.add(MEMBER, EVENT);

        verify(mapper, times(1)).increaseWishCount(EVENT);
    }

    @Test
    void 새로_찜하면_응답의_찜_수에도_내_찜이_들어간다() {
        when(mapper.insert(MEMBER, EVENT)).thenReturn(1);

        assertThat(service.add(MEMBER, EVENT).wishCount()).isEqualTo(1);
    }

    @Test
    void 찜을_지웠을_때만_찜_수를_내린다() {
        when(mapper.deleteById(MEMBER, EVENT)).thenReturn(1, 0);

        service.remove(MEMBER, EVENT);
        service.remove(MEMBER, EVENT);

        verify(mapper, times(1)).decreaseWishCount(EVENT);
    }

    @Test
    void 공개되지_않은_행사는_찜하지_않고_찜_수도_그대로다() {
        when(mapper.findById(EVENT)).thenReturn(null);

        assertThatThrownBy(() -> service.add(MEMBER, EVENT)).isInstanceOf(ResponseStatusException.class);
        verify(mapper, never()).insert(anyLong(), anyLong());
        verify(mapper, never()).increaseWishCount(anyLong());
    }
}
