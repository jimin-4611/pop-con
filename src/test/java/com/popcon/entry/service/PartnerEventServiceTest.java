package com.popcon.entry.service;

import com.popcon.common.MapperXml;
import com.popcon.common.dto.PageRequest;
import com.popcon.entry.dto.EntryRows.PartnerEventRow;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import com.popcon.ticketing.service.TicketingRegistrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [P] 관계자 "내 행사": 지정석 수정/보기 구분(BBF-26), 지정석 좌석 수(BBE-10), 정지 안내(BBE-9) */
class PartnerEventServiceTest {
    private static final long PARTNER = 5L;

    private EntryRegistrationMapper mapper;
    private TicketingRegistrationService ticketing;
    private PartnerEventService service;

    @BeforeEach
    void setUp() {
        mapper = mock(EntryRegistrationMapper.class);
        ticketing = mock(TicketingRegistrationService.class);
        service = new PartnerEventService(mapper, ticketing);
        when(mapper.isActivePartner(PARTNER)).thenReturn(true);
    }

    private static PartnerEventRow row(long eventId, String saleType, Long ticketingId) {
        return new PartnerEventRow(eventId, "행사", "PERFORMANCE", saleType, "APPROVED",
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 2), null, null,
                LocalDateTime.of(2026, 12, 1, 10, 0), null, ticketingId, 1, 100, 1);
    }

    @Test
    void 지정석은_수정_화면과_같은_판단으로_고칠_수_있는지_채운다() {
        when(mapper.countPartnerEvents(PARTNER)).thenReturn(3L);
        when(mapper.findPartnerEvents(PARTNER, 0, 20)).thenReturn(List.of(
                row(1, "SEAT", 11L), row(2, "SEAT", 12L), row(3, "ENTRY", null)));
        when(ticketing.isEditable(11L)).thenReturn(true);
        when(ticketing.isEditable(12L)).thenReturn(false);

        List<PartnerEventRow> rows = service.myEvents(PARTNER, new PageRequest(1, 20)).getContent();

        assertThat(rows).extracting(PartnerEventRow::editable).containsExactly(true, false, null);
        assertThat(rows.get(0).totalQty()).isEqualTo(100);
    }

    @Test
    void 정지된_관계자에게는_정지를_알린다() {
        when(mapper.isActivePartner(PARTNER)).thenReturn(false);
        when(mapper.isSuspended(PARTNER)).thenReturn(true);

        assertThatThrownBy(() -> service.myEvents(PARTNER, new PageRequest(1, 20)))
                .isInstanceOfSatisfying(EntryException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(e.getMessage()).isEqualTo(PartnerEventService.SUSPENDED_MESSAGE);
                });
        verify(ticketing, never()).isEditable(anyLong());
    }

    @Test
    void 지정석_판매_수량은_모든_회차_좌석과_예매_확정_좌석으로_센다() throws Exception {
        String sql = MapperXml.load("mapper/entry/EntryRegistrationMapper.xml")
                .sql("com.popcon.entry.mapper.EntryRegistrationMapper.findPartnerEvents",
                        Map.of("ownerId", PARTNER, "offset", 0, "size", 20)).replaceAll("\\s+", " ");

        assertThat(sql).contains("CASE WHEN e.sale_type = 'SEAT'")
                .contains("re.event_id = e.event_id OR re.parent_event_id = e.event_id")
                .contains("ls.status = 'BOOKED'");
    }
}
