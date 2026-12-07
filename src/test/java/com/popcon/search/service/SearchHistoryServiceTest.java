package com.popcon.search.service;

import com.popcon.common.constant.Policy;
import com.popcon.search.mapper.SearchHistoryMapper;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [S] 최근 검색어 */
class SearchHistoryServiceTest {

    private final SearchHistoryMapper mapper = mock(SearchHistoryMapper.class);
    private final SearchHistoryService service = new SearchHistoryService(mapper,
            Clock.fixed(Instant.parse("2026-11-29T03:00:00.123Z"), ZoneId.of("Asia/Seoul")));

    @Test
    void 회원_행을_먼저_잠그고_검색어를_정리해_저장한_뒤_최근_N개만_남긴다() {
        when(mapper.lockMemberStatus(5L)).thenReturn("ACTIVE");

        service.record(5L, "  잔망   루피  ");

        InOrder order = inOrder(mapper);
        order.verify(mapper).lockMemberStatus(5L);
        order.verify(mapper).upsert(5L, "잔망 루피", LocalDateTime.of(2026, 11, 29, 12, 0, 0));
        order.verify(mapper).deleteOlderThanRecent(5L, Policy.SEARCH_HISTORY_SIZE);
    }

    @Test
    void 정지_회원이나_없는_회원은_검색_기록을_남기지_않는다() {
        when(mapper.lockMemberStatus(5L)).thenReturn("SUSPENDED");
        service.record(5L, "잔망 루피");
        when(mapper.lockMemberStatus(6L)).thenReturn(null);
        service.record(6L, "잔망 루피");

        verify(mapper, never()).upsert(anyLong(), anyString(), any());
        verify(mapper, never()).deleteOlderThanRecent(anyLong(), anyInt());
    }

    @Test
    void 빈_검색어나_너무_긴_검색어는_저장하지_않는다() {
        service.record(5L, "   ");
        service.record(5L, "가".repeat(Policy.SEARCH_MAX_KEYWORD_LENGTH + 1));

        verify(mapper, never()).upsert(anyLong(), anyString(), any());
        assertThat(SearchHistoryService.normalize(null)).isNull();
    }

    @Test
    void 남의_기록은_지워지지_않는다() {
        when(mapper.deleteById(5L, 10L)).thenReturn(0);
        assertThat(service.delete(5L, 10L)).isFalse();
        when(mapper.deleteById(5L, 11L)).thenReturn(1);
        assertThat(service.delete(5L, 11L)).isTrue();
    }
}
