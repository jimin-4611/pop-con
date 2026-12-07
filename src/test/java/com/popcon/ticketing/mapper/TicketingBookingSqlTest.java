package com.popcon.ticketing.mapper;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-06][T-08][T-10] 예매 SQL (DB 없이 XML을 펼쳐 확인한다). 실제 MySQL 실행은 이 테스트로 확인하지 않는다.
 * - BBC-8: 예매 상태의 결제 상태는 환불 요청(payment_refund)을 보고 REFUNDED·REFUNDING·PARTIALLY_REFUNDED를 보여 준다
 * - BBF-4: 내 선점 조회는 결제 전·결제 중 직접 선점만 (그룹 예매·구매권·당첨 좌석 예매 제외)
 * - BBC-5: 내가 이미 예매한 좌석 찾기
 */
class TicketingBookingSqlTest {
    private static final String NS = "com.popcon.ticketing.mapper.TicketingBookingMapper.";

    private MapperXml xml;

    @BeforeEach
    void setUp() throws Exception {
        xml = MapperXml.load("mapper/ticketing/TicketingBookingMapper.xml");
    }

    /** 줄바꿈까지 공백 하나로 펼친다 */
    private String sql(String id, Map<String, Object> params) {
        return xml.sql(NS + id, params).replaceAll("\\s+", " ").trim();
    }

    private static Map<String, Object> params(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], pairs[i + 1]);
        return map;
    }

    @Test
    void 예매_상태의_결제_상태는_환불을_반영한다() {
        String sql = sql("findReservationView", params("reservationId", 1L, "memberId", 2L));

        assertThat(sql)
                .contains("WHEN p.status = 'APPROVED' AND EXISTS (SELECT 1 FROM payment_refund x WHERE x.payment_id = p.payment_id)")
                .contains("(SELECT SUM(x.amount + x.fee) FROM payment_refund x WHERE x.payment_id = p.payment_id) >= p.amount")
                .contains("x.status <> 'DONE'")
                .contains("'REFUNDING', 'REFUNDED'")
                .contains("ELSE 'PARTIALLY_REFUNDED'")
                .contains("ELSE p.status END AS payment_status")
                .contains("WHERE r.reservation_id = ? AND r.member_id = ?");
    }

    @Test
    void 내_선점은_직접_선점한_결제_전_결제_중_예매만_최근_한_건() {
        String sql = sql("findMyActiveHold", params("memberId", 2L, "eventId", 7L));

        assertThat(sql)
                .contains("WHERE r.member_id = ? AND r.event_id = ? AND r.status = 'PENDING'")
                .contains("NOT EXISTS (SELECT 1 FROM group_booking_member gm WHERE gm.reservation_id = r.reservation_id)")
                .contains("AND NOT EXISTS (SELECT 1 FROM reservation_item ri")
                .contains("FROM waitlist_offer o")
                .contains("FROM lottery_win_seat w")
                .contains("s.status = 'HOLD' AND s.hold_member_id = r.member_id) AS hold_expires_at")
                .contains("p.status IN ('REQUESTED', 'UNKNOWN', 'APPROVED')) AS payment_started")
                .contains("ORDER BY r.reservation_id DESC LIMIT 1");
    }

    @Test
    void 구매권_당첨_좌석_예매_확인은_없는_예매도_false로_돌려준다() {
        String sql = sql("isOfferReservation", params("reservationId", 1L));

        assertThat(sql).startsWith("SELECT EXISTS (SELECT 1 FROM reservation r WHERE r.reservation_id = ?")
                .contains("o.member_id = r.member_id AND o.status = 'OFFERED'")
                .contains("e.member_id = r.member_id AND w.status = 'OFFERED'");
    }

    @Test
    void 내가_예매한_좌석은_확정된_내_예매_상세에서_찾는다() {
        String sql = sql("findMyConfirmedSeatIds", params("memberId", 2L, "layoutId", 9L, "seatIds", List.of(10L, 11L)));

        assertThat(sql)
                .contains("WHERE r.member_id = ? AND ri.layout_id = ? AND ri.status = 'CONFIRMED' AND ri.seat_id IN ( ? , ? )");
    }
}
