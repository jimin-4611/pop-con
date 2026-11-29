package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.funding.dto.FundingDtos.AdForm;
import com.popcon.funding.dto.FundingDtos.BusForm;
import com.popcon.funding.dto.FundingDtos.FundingDetail;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.PledgeRequest;
import com.popcon.funding.dto.FundingDtos.PledgeView;
import com.popcon.funding.dto.FundingDtos.RewardForm;
import com.popcon.funding.dto.FundingDtos.SavedFunding;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * [F] 등록 → 심사 → 후원 → 결제 확정 → 취소 → 정산까지 실제 MySQL로 한 바퀴 (모든 매퍼 SQL을 한 번씩 실행).
 * FundingPledgeConcurrencyIntegrationTest와 같은 조건(로컬 DB, POPCON_FUNDING_DB_INTEGRATION=true)에서만 돈다.
 * 공유 원격 DB(.env)에는 절대 돌리지 않는다.
 */
@SpringBootTest(properties = {
        "popcon.funding.scheduler-enabled=false",
        "popcon.email-verification.enabled=false",
})
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "POPCON_FUNDING_DB_INTEGRATION", matches = "true")
@Timeout(120)
class FundingFlowIntegrationTest {

    @Autowired FundingPartnerService partnerService;
    @Autowired FundingAdminService adminService;
    @Autowired FundingPledgeService pledgeService;
    @Autowired FundingSettlementService settlementService;
    @Autowired FundingQueryService queryService;
    @Autowired FundingWishService wishService;
    @Autowired FundingPostService postService;
    @Autowired JdbcTemplate jdbc;

    private final String tag = "ff" + Long.toString(System.nanoTime(), 36).substring(0, 6);
    private final List<Long> fundingIds = new ArrayList<>();
    private final List<Long> memberIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (long fundingId : fundingIds) {
            jdbc.update("DELETE FROM funding_post WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_wish WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_pledge WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_bus WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_ad WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding_reward WHERE funding_id = ?", fundingId);
            jdbc.update("DELETE FROM funding WHERE funding_id = ?", fundingId);
        }
        for (long memberId : memberIds) {
            jdbc.update("DELETE FROM notification WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member_partner_type WHERE member_id = ?", memberId);
            jdbc.update("DELETE FROM member WHERE member_id = ?", memberId);
        }
    }

    @Test
    void 버스_펀딩_등록부터_성공_정산까지() {
        long organizer = member("o", "ROLE_PARTNER");
        jdbc.update("INSERT INTO member_partner_type (member_id, partner_type) VALUES (?, 'ORGANIZER')", organizer);
        long admin = member("a", "ROLE_ADMIN");
        long fan1 = member("u1", "ROLE_USER");
        long fan2 = member("u2", "ROLE_USER");
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);

        FundingForm form = new FundingForm("BUS", null, "콘서트 팬 버스", "부산에서 함께 가요", "상세", null, 60_000,
                now.minusHours(1), now.plusDays(2),
                List.of(new RewardForm("왕복 좌석", null, 30_000, 40, 2)),
                List.of(new BusForm("부산 1호차", "부산역", now.plusDays(3), null, 40, 1),
                        new BusForm("부산 2호차", "부산역", now.plusDays(3), null, 40, 10)), null, null);
        SavedFunding draft = partnerService.create(organizer, form);
        fundingIds.add(draft.fundingId());
        long fundingId = draft.fundingId();

        // ③ 낙관적 락: 오래된 version으로 고치면 실패, 맞는 version이면 성공
        SavedFunding edited = partnerService.update(organizer, fundingId, withVersion(form, draft.version()));
        assertThat(edited.version()).isEqualTo(draft.version() + 1);
        assertThatThrownBy(() -> partnerService.update(organizer, fundingId, withVersion(form, draft.version())))
                .hasMessageContaining("다른 곳에서 먼저 수정했어요");

        partnerService.submit(organizer, fundingId, edited.version());
        assertThat(adminService.list(admin, "PENDING", new PageRequest()).getContent())
                .anyMatch(row -> row.fundingId() == fundingId && row.busCount() == 2);
        adminService.approve(admin, fundingId);

        FundingDetail detail = queryService.detail(fundingId, fan1);
        assertThat(detail.funding().phase()).isEqualTo("ONGOING");
        long rewardId = detail.rewards().get(0).rewardId();
        long bus1 = detail.buses().get(0).busId();
        long bus2 = detail.buses().get(1).busId();
        assertThat(queryService.list("BUS", null, "ONGOING", "ENDING", new PageRequest()).getContent())
                .anyMatch(card -> card.fundingId() == fundingId);

        // 후원 선점 → 테스트 결제 확정
        PledgeView p1 = pledgeService.pledge(fan1, fundingId, new PledgeRequest(rewardId, bus1, 2));
        assertThat(p1.status()).isEqualTo("PENDING");
        assertThat(p1.amount()).isEqualTo(60_000);
        assertThat(pledgeService.confirmTestPayment(fan1, p1.pledgeId()).status()).isEqualTo("PLEDGED");
        assertThat(pledgeService.confirmTestPayment(fan1, p1.pledgeId()).status()).isEqualTo("PLEDGED");
        PledgeView p2 = pledgeService.pledge(fan2, fundingId, new PledgeRequest(rewardId, bus2, 1));
        pledgeService.confirmTestPayment(fan2, p2.pledgeId());
        PledgeView p3 = pledgeService.pledge(fan2, fundingId, new PledgeRequest(rewardId, bus1, 1));
        assertThat(pledgeService.cancel(fan2, p3.pledgeId()).status()).isEqualTo("CANCELLED");

        assertThat(queryService.detail(fundingId, null).funding().pledgedAmount()).isEqualTo(90_000);
        assertThat(intValue("SELECT sold_qty FROM funding_reward WHERE reward_id = ?", rewardId)).isEqualTo(3);
        assertThat(pledgeService.myPledges(fan2, new PageRequest()).getTotalCount()).isEqualTo(2);
        assertThat(partnerService.backers(organizer, fundingId, new PageRequest()).getTotalCount()).isEqualTo(2);

        // 찜·댓글·소식
        wishService.wish(fan1, fundingId);
        wishService.wish(fan1, fundingId);
        assertThat(queryService.detail(fundingId, fan1).funding().wishCount()).isEqualTo(1);
        assertThat(wishService.myWishes(fan1, new PageRequest()).getTotalCount()).isEqualTo(1);
        wishService.unwish(fan1, fundingId);
        postService.comment(fan2, fundingId, "응원해요!");
        partnerService.postNotice(organizer, fundingId, "출발 장소 안내");
        assertThat(queryService.posts(fundingId, "COMMENT", fan2, new PageRequest()).getContent())
                .singleElement().satisfies(post -> assertThat(post.mine()).isTrue());
        assertThat(queryService.posts(fundingId, "NOTICE", null, new PageRequest()).getTotalCount()).isEqualTo(1);

        // 마감 → 정산: 목표 달성, 2호차는 최소 인원(10명) 미달로 취소·환불
        jdbc.update("UPDATE funding SET ends_at = ? WHERE funding_id = ?", now.minusMinutes(1), fundingId);
        assertThat(settlementService.settle(fundingId, now)).isEqualTo("SUCCEEDED");
        assertThat(settlementService.settle(fundingId, now)).isNull();
        assertThat(stringValue("SELECT status FROM funding_bus WHERE bus_id = ?", bus1)).isEqualTo("CONFIRMED");
        assertThat(stringValue("SELECT status FROM funding_bus WHERE bus_id = ?", bus2)).isEqualTo("CANCELLED");
        assertThat(stringValue("SELECT status FROM funding_pledge WHERE pledge_id = ?", p2.pledgeId())).isEqualTo("REFUNDED");
        assertThat(stringValue("SELECT status FROM funding_pledge WHERE pledge_id = ?", p1.pledgeId())).isEqualTo("PLEDGED");
        assertThat(intValue("SELECT COUNT(*) FROM notification WHERE member_id = ? AND type = 'FUNDING'", fan1))
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void 목표_미달이면_실패로_정산하고_환불하며_만료된_선점은_수량을_돌려준다() {
        long organizer = member("o", "ROLE_PARTNER");
        jdbc.update("INSERT INTO member_partner_type (member_id, partner_type) VALUES (?, 'ORGANIZER')", organizer);
        long admin = member("a", "ROLE_ADMIN");
        long fan = member("u", "ROLE_USER");
        LocalDateTime now = LocalDateTime.now(Policy.ZONE).withNano(0);

        FundingForm form = new FundingForm("AD", null, "생일 광고", null, null, null, 1_000_000,
                now.minusHours(1), now.plusDays(2), List.of(new RewardForm("응원", null, 10_000, 100, 4)), null,
                new AdForm("삼성역", LocalDate.now(Policy.ZONE).plusDays(10), LocalDate.now(Policy.ZONE).plusDays(20), null),
                null);
        SavedFunding draft = partnerService.create(organizer, form);
        fundingIds.add(draft.fundingId());
        long fundingId = draft.fundingId();
        partnerService.submit(organizer, fundingId, draft.version());
        adminService.approve(admin, fundingId);
        assertThat(partnerService.detail(organizer, fundingId).ad().adPlace()).isEqualTo("삼성역");

        long rewardId = queryService.detail(fundingId, fan).rewards().get(0).rewardId();
        PledgeView paid = pledgeService.pledge(fan, fundingId, new PledgeRequest(rewardId, null, 1));
        pledgeService.confirmTestPayment(fan, paid.pledgeId());
        PledgeView held = pledgeService.pledge(fan, fundingId, new PledgeRequest(rewardId, null, 2));

        // 선점 만료
        LocalDateTime later = now.plusMinutes(Policy.FUNDING_PLEDGE_HOLD_MINUTES + 1);
        assertThat(pledgeService.expire(held.pledgeId(), later)).isTrue();
        assertThat(pledgeService.expire(held.pledgeId(), later)).isFalse();
        assertThat(intValue("SELECT sold_qty FROM funding_reward WHERE reward_id = ?", rewardId)).isEqualTo(1);

        jdbc.update("UPDATE funding SET ends_at = ? WHERE funding_id = ?", now.minusMinutes(1), fundingId);
        assertThat(settlementService.settle(fundingId, now)).isEqualTo("FAILED");
        assertThat(stringValue("SELECT status FROM funding_pledge WHERE pledge_id = ?", paid.pledgeId())).isEqualTo("REFUNDED");
        assertThat(queryService.list(null, null, "CLOSED", "LATEST", new PageRequest()).getContent())
                .anyMatch(card -> card.fundingId() == fundingId && card.phase().equals("FAILED"));
        assertThat(partnerService.list(organizer, new PageRequest()).getTotalCount()).isEqualTo(1);
    }

    private static FundingForm withVersion(FundingForm f, int version) {
        return new FundingForm(f.typeCode(), f.eventId(), f.title(), f.summary(), f.description(), f.imageUrl(),
                f.goalAmount(), f.startsAt(), f.endsAt(), f.rewards(), f.buses(), f.ad(), version);
    }

    private long member(String kind, String role) {
        String login = tag + kind;
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("INSERT INTO member (login_id, nickname, email,"
                    + " email_verified, role, status) VALUES (?, ?, ?, 1, ?, 'ACTIVE')", Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, login);
            statement.setString(2, login);
            statement.setString(3, login + "@popcon.invalid");
            statement.setString(4, role);
            return statement;
        }, keys);
        long id = keys.getKey().longValue();
        memberIds.add(id);
        return id;
    }

    private int intValue(String sql, long id) {
        Integer value = jdbc.queryForObject(sql, Integer.class, id);
        return value == null ? 0 : value;
    }

    private String stringValue(String sql, long id) {
        return jdbc.queryForObject(sql, String.class, id);
    }
}
