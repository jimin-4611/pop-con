package com.popcon.entry;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.entry.dto.EntryRegistrationRequest;
import com.popcon.entry.dto.EntryRegistrationRequest.Slot;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.entry.service.EntryException;
import com.popcon.entry.service.EntryRegistrationService;
import com.popcon.entry.service.EntryReviewService;
import com.popcon.entry.service.EntryTicketService;
import com.popcon.entry.service.PartnerEventService;
import com.popcon.event.dto.EventCard;
import com.popcon.event.service.EventScheduleService;
import com.popcon.review.mapper.ReviewMapper;
import com.popcon.review.service.ReportService;
import com.popcon.review.service.ReviewService;
import com.popcon.search.dto.EventIndexRow;
import com.popcon.search.mapper.SearchEventMapper;
import com.popcon.search.mapper.SearchIndexRetryMapper;
import com.popcon.search.service.SearchHistoryService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [S][C][P] 파트 2 MyBatis SQL을 실제 MySQL에서 한 번씩 돌려 본다 (테스트 트랜잭션은 끝나면 롤백).
 * team-dev 스키마(docker/team-dev/mysql 01~04)와 데모 회원(demo_admin, demo_organizer, demo_buyer)이 있는 빈 로컬 DB에서만.
 * 공유 팀 DB에서는 돌리지 않는다.
 * 실행: POPCON_DB_INTEGRATION=true MYSQL_HOST=... MYSQL_PORT=... MYSQL_DATABASE=... MYSQL_USER=... MYSQL_PASSWORD=...
 *       ./gradlew test --tests '*PartTwoSqlIntegrationTest'
 */
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.rabbitmq.listener.direct.auto-startup=false",
        "popcon.search.engine-enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_DB_INTEGRATION", matches = "true")
@Transactional
class PartTwoSqlIntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired EntryRegistrationService registrationService;
    @Autowired PartnerEventService partnerEventService;
    @Autowired EntryReviewService entryReviewService;
    @Autowired EntryTicketService entryTicketService;
    @Autowired EntryTicketMapper entryTicketMapper;
    @Autowired EventScheduleService scheduleService;
    @Autowired SearchEventMapper searchEventMapper;
    @Autowired SearchIndexRetryMapper retryMapper;
    @Autowired SearchHistoryService historyService;
    @Autowired ReviewService reviewService;
    @Autowired ReviewMapper reviewMapper;
    @Autowired ReportService reportService;

    @Test
    void 일반예매_등록부터_예매_리뷰_신고_검색까지_SQL이_돈다() {
        long admin = memberId("demo_admin");
        long organizer = memberId("demo_organizer");
        long buyer = memberId("demo_buyer");
        LocalDate today = LocalDate.now(Policy.ZONE);
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);

        // [P] 등록 → 내 행사 → 심사 → 승인
        var registered = registrationService.register(organizer, new EntryRegistrationRequest(
                "SQL 확인용 겨울 팝업", "POPUP", "설명", null, "성수 테스트홀", "서울 성동구 테스트로 1",
                today, today.plusDays(10), now.minusHours(1), today.plusDays(2).atTime(9, 0), 4, 0,
                List.of(new Slot(today.plusDays(2), LocalTime.of(10, 0), LocalTime.of(11, 0), 5),
                        new Slot(today.plusDays(3), LocalTime.of(14, 0), LocalTime.of(15, 0), 3))));
        long eventId = registered.eventId();
        var mine = partnerEventService.myEvents(organizer, new PageRequest(1, 20)).getContent();
        assertThat(mine).anySatisfy(e -> {
            assertThat(e.eventId()).isEqualTo(eventId);
            assertThat(e.status()).isEqualTo("PENDING");
            assertThat(e.scheduleCount()).isEqualTo(2);
            assertThat(e.totalQty()).isEqualTo(8);
        });
        assertThat(entryReviewService.list(admin, EntryReviewService.Status.PENDING, new PageRequest(1, 20))
                .getContent()).anySatisfy(r -> assertThat(r.eventId()).isEqualTo(eventId));
        entryReviewService.approve(admin, eventId);

        // [C-05] 회차, [P] 입장권
        var schedules = scheduleService.findSchedules(eventId);
        assertThat(schedules.schedules()).hasSize(2);
        assertThat(schedules.schedules().get(0).remaining()).isEqualTo(5);
        assertThat(schedules.schedules()).allSatisfy(s -> assertThat(s.bookable()).isTrue());
        var types = entryTicketService.listTypes(eventId).types();
        assertThat(types).hasSize(2).allSatisfy(t -> assertThat(t.state()).isEqualTo(EntryTicketService.SaleState.ON_SALE));
        long firstType = types.get(0).ticketTypeId();

        var hold = entryTicketService.hold(buyer, firstType, 2);
        assertThat(entryTicketService.listTypes(eventId).types().get(0).remaining()).isEqualTo(3);
        var confirmed = entryTicketService.confirm(buyer, hold.holdId());
        assertThat(confirmed.status()).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT sold_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, firstType)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT held_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, firstType)).isZero();
        assertThatThrownBy(() -> entryTicketService.hold(buyer, firstType, 3)).isInstanceOf(EntryException.class);

        var released = entryTicketService.hold(buyer, firstType, 1);
        entryTicketService.release(buyer, released.holdId());
        var expiring = entryTicketService.hold(buyer, firstType, 1);
        jdbc.update("UPDATE entry_hold SET expires_at = ? WHERE hold_id = ?", now.minusMinutes(1), expiring.holdId());
        assertThat(entryTicketMapper.findExpiredHolds(now, 100))
                .anySatisfy(h -> assertThat(h.holdId()).isEqualTo(expiring.holdId()));
        assertThat(entryTicketService.expire(expiring.holdId(), firstType, 1)).isTrue();
        assertThat(jdbc.queryForObject("SELECT held_qty FROM entry_ticket_type WHERE ticket_type_id = ?",
                Integer.class, firstType)).isZero();
        assertThat(entryTicketService.myHolds(buyer)).anySatisfy(h -> assertThat(h.holdId()).isEqualTo(hold.holdId()));

        // [C-04] 그날 예매할 수 있는 티켓팅 (쿼리가 돌기만 하면 된다. 데모 지정석 티켓팅이 있으면 나온다)
        assertThat(scheduleService.findBookableOn(today)).isNotNull();

        // [S] 색인·검색 SQL
        EventIndexRow row = searchEventMapper.findIndexRow(eventId);
        assertThat(row.isVisible()).isTrue();
        assertThat(row.venueName()).isEqualTo("성수 테스트홀");
        assertThat(searchEventMapper.findVisibleIndexRows(0, 500)).extracting(EventIndexRow::eventId).contains(eventId);
        assertThat(searchEventMapper.findChangedIndexRows(now.minusHours(1), 0, 500))
                .extracting(EventIndexRow::eventId).contains(eventId);
        assertThat(searchEventMapper.findTags(List.of(eventId))).isEmpty();
        assertThat(searchEventMapper.findCardsByIds(List.of(eventId), today))
                .extracting(EventCard::getTitle).containsExactly("SQL 확인용 겨울 팝업");

        retryMapper.insert(eventId, "UPSERT", "down", now.minusSeconds(1));
        assertThat(retryMapper.updatePending(eventId, "DELETE", "down again")).isEqualTo(1);
        var due = retryMapper.findDue(now, 10);
        assertThat(due).anySatisfy(r -> assertThat(r.action()).isEqualTo("DELETE"));
        long retryId = due.stream().filter(r -> r.eventId() == eventId).findFirst().orElseThrow().retryId();
        assertThat(retryMapper.markFailed(retryId, "PENDING", "x", now.plusMinutes(1))).isEqualTo(1);
        assertThat(retryMapper.markDone(retryId)).isEqualTo(1);

        // [S] 최근 검색어: 회원당 10개까지
        for (int i = 0; i < Policy.SEARCH_HISTORY_SIZE + 2; i++) {
            historyService.record(buyer, "검색어 " + i);
        }
        historyService.record(buyer, "검색어 0");
        var recent = historyService.recent(buyer);
        assertThat(recent).hasSize(Policy.SEARCH_HISTORY_SIZE);
        assertThat(historyService.delete(buyer, recent.get(0).historyId())).isTrue();
        assertThat(historyService.delete(organizer, recent.get(1).historyId())).isFalse();
        historyService.clear(buyer);
        assertThat(historyService.recent(buyer)).isEmpty();

        // [C] 리뷰: 확정 예매가 있어도 산 회차가 끝나기 전에는 못 쓰고, 회차가 끝나면 예매자 리뷰
        assertThat(reviewMapper.findUsedTicketId(buyer, eventId)).isNull();
        assertThat(reviewMapper.countEndedBookings(buyer, eventId, now)).isZero();
        assertThat(reviewService.eligibility(eventId, buyer).canWrite()).isFalse();
        jdbc.update("UPDATE event_schedule s JOIN entry_ticket_type t ON t.schedule_id = s.schedule_id"
                + " SET s.starts_at = ?, s.ends_at = ? WHERE t.ticket_type_id = ?",
                now.minusHours(2), now.minusHours(1), firstType);
        assertThat(reviewMapper.countEndedBookings(buyer, eventId, now)).isEqualTo(1);
        assertThat(reviewService.eligibility(eventId, buyer).canWrite()).isTrue();
        var review = reviewService.write(eventId, buyer, 5, "재미있어요");
        reviewService.update(eventId, review.reviewId(), buyer, 4, "재미있어요!");
        var page = reviewService.list(eventId, buyer, new PageRequest(1, 10));
        assertThat(page.reviewCount()).isEqualTo(1);
        assertThat(page.averageRating()).isEqualTo(4.0);
        assertThat(page.page().getContent().get(0).mine()).isTrue();
        assertThat(reviewService.eligibility(eventId, organizer).canWrite()).isFalse();

        // [C] 신고 → 관리자 숨김
        reportService.report(organizer, "REVIEW", review.reviewId(), "ABUSE", "확인 부탁");
        var reports = reportService.adminList(admin, "PENDING", new PageRequest(1, 20)).getContent();
        var reviewReport = reports.stream().filter(r -> r.targetId() == review.reviewId()
                && "REVIEW".equals(r.targetType())).findFirst().orElseThrow();
        assertThat(reviewReport.eventTitle()).isEqualTo("SQL 확인용 겨울 팝업");
        assertThat(reviewReport.targetText()).isEqualTo("재미있어요!");
        assertThat(reportService.hideTarget(admin, reviewReport.reportId())).isEqualTo(1);
        assertThat(reviewService.list(eventId, null, new PageRequest(1, 10)).reviewCount()).isZero();

        reportService.report(buyer, "EVENT", eventId, "FALSE_INFO", null);
        var eventReport = reportService.adminList(admin, "PENDING", new PageRequest(1, 20)).getContent().stream()
                .filter(r -> r.targetId() == eventId && "EVENT".equals(r.targetType())).findFirst().orElseThrow();
        assertThat(eventReport.targetAuthorNickname()).isNotBlank();
        reportService.hideTarget(admin, eventReport.reportId());
        assertThat(searchEventMapper.findIndexRow(eventId).isVisible()).isFalse();
        assertThat(searchEventMapper.findCardsByIds(List.of(eventId), today)).isEmpty();
    }

    private long memberId(String loginId) {
        return jdbc.queryForObject("SELECT member_id FROM member WHERE login_id = ?", Long.class, loginId);
    }
}
