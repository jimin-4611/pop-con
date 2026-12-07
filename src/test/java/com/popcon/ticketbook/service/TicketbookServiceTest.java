package com.popcon.ticketbook.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.popcon.common.constant.Policy;
import com.popcon.ticketbook.dto.TicketbookDtos.Entry;
import com.popcon.ticketbook.dto.TicketbookDtos.EntryStatus;
import com.popcon.ticketbook.dto.TicketbookDtos.RecapStats;
import com.popcon.ticketbook.dto.TicketbookDtos.RecordRequest;
import com.popcon.ticketbook.dto.TicketbookDtos.TicketbookPage;
import com.popcon.ticketbook.mapper.TicketbookMapper;
import com.popcon.ticketbook.mapper.TicketbookMapper.EntryRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.RecapCacheRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.RecordRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.TicketRef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [H-01] 티켓북, [H-02] 관람 기록, [H-04] 결산 캐시 */
class TicketbookServiceTest {

    private TicketbookMapper mapper;
    private ObjectMapper objectMapper;
    private TicketbookService service;
    private int thisYear;

    @BeforeEach
    void setUp() {
        mapper = mock(TicketbookMapper.class);
        objectMapper = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        service = new TicketbookService(mapper, objectMapper);
        thisYear = LocalDateTime.now(Policy.ZONE).getYear();
        when(mapper.findRecords(anyLong(), anyList())).thenReturn(List.of());
        when(mapper.findYears(anyLong())).thenReturn(List.of(thisYear));
    }

    @Test
    void 입장했거나_끝난_행사는_VIEWED_아직이면_UPCOMING() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        EntryRow ended = row(1, now.minusDays(3), now.minusDays(3).plusHours(2), 0, null);
        EntryRow checkedIn = row(2, now.minusHours(1), now.plusHours(1), 1, now.minusHours(1));
        EntryRow upcoming = row(3, now.plusDays(5), now.plusDays(5).plusHours(2), 0, null);
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of(upcoming, checkedIn, ended));
        when(mapper.findRecords(eq(1L), anyList())).thenReturn(List.of(new RecordRow(9, 1, 5, "최고", now)));

        TicketbookPage page = service.ticketbook(1L, null);

        assertThat(page.year()).isEqualTo(thisYear);
        assertThat(page.entries()).extracting(Entry::status)
                .containsExactly(EntryStatus.UPCOMING, EntryStatus.VIEWED, EntryStatus.VIEWED);
        assertThat(page.viewedCount()).isEqualTo(2);
        assertThat(page.upcomingCount()).isEqualTo(1);
        Entry first = page.entries().get(2);
        assertThat(first.rating()).isEqualTo(5);
        assertThat(first.memo()).isEqualTo("최고");
        assertThat(page.entries().get(0).recordEditable()).isFalse();
        assertThat(page.entries().get(1).recordEditable()).isTrue();
    }

    @Test
    void 이상한_연도는_거절한다() {
        assertThatThrownBy(() -> service.ticketbook(1L, 1999))
                .isInstanceOf(TicketbookException.class)
                .extracting("status").isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void 메모를_처음_남기면_대표_티켓으로_기록을_만들고_결산_캐시를_지운다() {
        LocalDateTime start = LocalDateTime.now(Policy.ZONE).minusDays(1);
        when(mapper.findTicketRef(1L, 7L)).thenReturn(new TicketRef(70L, null, start, start.plusHours(2)));
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of(row(7, start, start.plusHours(2), 0, null)));

        service.saveRecord(1L, 7L, new RecordRequest(4, "  다시 보고 싶다 "));

        verify(mapper).upsertRecord(1L, 7L, 70L, start, 4, "다시 보고 싶다");
        verify(mapper).deleteRecap(1L, start.getYear());
    }

    @Test
    void 이미_있는_기록은_고친다() {
        LocalDateTime start = LocalDateTime.now(Policy.ZONE).minusDays(1);
        when(mapper.findTicketRef(1L, 7L)).thenReturn(new TicketRef(70L, null, start, start.plusHours(2)));
        when(mapper.findRecord(1L, 7L)).thenReturn(new RecordRow(9, 7, 3, "전", start));
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of(row(7, start, start.plusHours(2), 0, null)));

        service.saveRecord(1L, 7L, new RecordRequest(null, ""));

        verify(mapper).updateRecord(9L, 1L, null, null);
        verify(mapper, never()).upsertRecord(anyLong(), anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    void 동시에_처음_저장해도_한_문장_upsert라_다시_읽어_고치지_않는다() {
        // 두 요청이 모두 기록 없음을 본 경우: 뒤의 요청은 UNIQUE(ticket_id)에서 만나 같은 문장 안에서 고친다
        LocalDateTime start = LocalDateTime.now(Policy.ZONE).minusDays(1);
        when(mapper.findTicketRef(1L, 7L)).thenReturn(new TicketRef(70L, null, start, start.plusHours(2)));
        when(mapper.upsertRecord(1L, 7L, 70L, start, 5, null)).thenReturn(2);
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of(row(7, start, start.plusHours(2), 0, null)));

        assertThat(service.saveRecord(1L, 7L, new RecordRequest(5, null)).eventId()).isEqualTo(7L);

        verify(mapper).upsertRecord(1L, 7L, 70L, start, 5, null);
        verify(mapper).findRecord(1L, 7L);
        verify(mapper, never()).updateRecord(anyLong(), anyLong(), any(), any());
        verify(mapper).deleteRecap(1L, start.getYear());
    }

    @Test
    void 티켓이_없는_행사에는_기록을_남길_수_없다() {
        assertThatThrownBy(() -> service.saveRecord(1L, 7L, new RecordRequest(5, null)))
                .isInstanceOf(TicketbookException.class)
                .extracting("status").isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void 공연_전에는_기록을_남길_수_없다() {
        LocalDateTime start = LocalDateTime.now(Policy.ZONE).plusDays(2);
        when(mapper.findTicketRef(1L, 7L)).thenReturn(new TicketRef(70L, null, start, start.plusHours(2)));

        assertThatThrownBy(() -> service.saveRecord(1L, 7L, new RecordRequest(5, null)))
                .isInstanceOf(TicketbookException.class)
                .extracting("status").isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void 별점은_1에서_5() {
        assertThatThrownBy(() -> service.saveRecord(1L, 7L, new RecordRequest(6, null)))
                .isInstanceOf(TicketbookException.class);
        assertThatThrownBy(() -> service.saveRecord(1L, 7L, new RecordRequest(null, "가".repeat(1001))))
                .isInstanceOf(TicketbookException.class);
        verify(mapper, never()).findTicketRef(anyLong(), anyLong());
    }

    @Test
    void 결산은_새로_계산하면_캐시에_저장한다() throws Exception {
        LocalDateTime start = LocalDateTime.of(thisYear, 1, 5, 19, 0);
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of(row(1, start, start.plusHours(2), 1, start)));

        RecapStats stats = service.recap(1L, thisYear);

        assertThat(stats.viewCount()).isEqualTo(1);
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(mapper).upsertRecap(eq(1L), eq(thisYear), json.capture(), any());
        assertThat(objectMapper.readValue(json.getValue(), RecapStats.class)).isEqualTo(stats);
    }

    @Test
    void 결산_캐시가_새것이면_다시_계산하지_않는다() throws Exception {
        RecapStats cached = RecapCalculator.compute(thisYear, List.of(), LocalDateTime.now(Policy.ZONE));
        when(mapper.findRecap(1L, thisYear)).thenReturn(new RecapCacheRow(3, objectMapper.writeValueAsString(cached),
                LocalDateTime.now(Policy.ZONE).minusMinutes(1)));

        assertThat(service.recap(1L, thisYear)).isEqualTo(cached);
        verify(mapper, never()).findEntries(anyLong(), any(), any());
        verify(mapper, never()).upsertRecap(anyLong(), anyInt(), anyString(), any());
    }

    @Test
    void 결산_캐시가_오래됐으면_다시_계산한다() {
        when(mapper.findRecap(1L, thisYear)).thenReturn(new RecapCacheRow(3, "{}",
                LocalDateTime.now(Policy.ZONE).minusMinutes(Policy.RECAP_CACHE_MINUTES + 1)));
        when(mapper.findEntries(eq(1L), any(), any())).thenReturn(List.of());

        service.recap(1L, thisYear);

        verify(mapper).upsertRecap(eq(1L), eq(thisYear), anyString(), any());
        verify(mapper, never()).findRecords(anyLong(), isNull());
    }

    @Test
    void 회차_행사는_칸마다_회차_번호를_싣고_단일_공연은_비워_둔다() {
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        EntryRow round = row(4, now.plusDays(2), now.plusDays(2).plusHours(2), 0, null, 3);
        EntryRow single = row(5, now.plusDays(3), now.plusDays(3).plusHours(2), 0, null, null);

        Entry roundEntry = TicketbookService.toEntry(round, null, now);
        Entry singleEntry = TicketbookService.toEntry(single, null, now);

        assertThat(roundEntry.roundNo()).isEqualTo(3);
        assertThat(singleEntry.roundNo()).isNull();
    }

    private static EntryRow row(long eventId, LocalDateTime startsAt, LocalDateTime endsAt, int used,
                                LocalDateTime usedAt) {
        return row(eventId, startsAt, endsAt, used, usedAt, null);
    }

    private static EntryRow row(long eventId, LocalDateTime startsAt, LocalDateTime endsAt, int used,
                                LocalDateTime usedAt, Integer roundNo) {
        return new EntryRow(eventId, "행사" + eventId, "PERFORMANCE", "뮤지컬", null, "블루스퀘어", "서울",
                startsAt, endsAt, 2, used, 120000, eventId * 10, usedAt, "A1, A2", roundNo);
    }
}
