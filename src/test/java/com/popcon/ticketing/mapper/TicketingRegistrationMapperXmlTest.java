package com.popcon.ticketing.mapper;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [P] 지정석 등록·수정·심사 SQL (DB 없이 XML만 펼쳐 본다) */
class TicketingRegistrationMapperXmlTest {

    private static final String EDIT = "com.popcon.ticketing.mapper.TicketingEditMapper.";
    private static final String REVIEW = "com.popcon.ticketing.mapper.TicketingReviewMapper.";

    @Test
    void 응모_없이_취소된_추첨은_판매_흔적이_아니다() throws Exception {
        String sql = MapperXml.load("mapper/ticketing/TicketingEditMapper.xml")
                .sql(EDIT + "hasSaleTrace", Map.of("eventId", 1L, "layoutId", 2L)).replaceAll("\\s+", " ");

        assertThat(sql).contains("FROM lottery l WHERE l.event_id = ?")
                .contains("l.status <> 'CANCELLED' OR EXISTS (SELECT 1 FROM lottery_entry le WHERE le.lottery_id = l.lottery_id)");
    }

    @Test
    void 회차를_지울_때는_응모_없이_취소된_추첨만_지운다() throws Exception {
        String sql = MapperXml.load("mapper/ticketing/TicketingEditMapper.xml")
                .sql(EDIT + "deleteEmptyCancelledLottery", Map.of("eventId", 1L)).replaceAll("\\s+", " ");

        assertThat(sql).contains("DELETE FROM lottery")
                .contains("status = 'CANCELLED'")
                .contains("NOT EXISTS (SELECT 1 FROM lottery_entry le WHERE le.lottery_id = lottery.lottery_id)");
    }

    @Test
    void 장소에_주소에서_찾은_지역_코드를_넣는다() throws Exception {
        MapperXml xml = MapperXml.load("mapper/ticketing/TicketingEditMapper.xml");
        assertThat(xml.sql(EDIT + "updateVenue", Map.of("venueId", 1L, "ownerId", 2L, "name", "n", "address", "a",
                "sidoCode", "11", "sigunguCode", "11140")))
                .contains("sido_code = ?, sigungu_code = ?")
                .contains("created_by = ?");
        assertThat(xml.sql(EDIT + "insertVenue", Map.of("name", "n", "address", "a", "createdBy", 2L,
                "sidoCode", "11", "sigunguCode", "11140")))
                .contains("INSERT INTO venue (name, address, created_by, sido_code, sigungu_code)");
    }

    @Test
    void 승인은_심사_대기_대표_배치도의_version을_먼저_잠가_읽는다() throws Exception {
        MapperXml xml = MapperXml.load("mapper/ticketing/TicketingReviewMapper.xml");
        String lock = xml.sql(REVIEW + "lockPendingLayoutVersion", Map.of("eventId", 1L)).replaceAll("\\s+", " ");

        assertThat(lock).contains("SELECT l.version FROM seat_layout l")
                .contains("e.status = 'PENDING'")
                .contains("e.parent_event_id IS NULL")
                .contains("FOR UPDATE");
        assertThat(xml.sql(REVIEW + "findPage", Map.of("status", "PENDING", "offset", 0, "size", 10)))
                .contains("AS version");
    }
}
