package com.popcon.funding.service;

import com.popcon.funding.dto.FundingDtos.AdForm;
import com.popcon.funding.dto.FundingDtos.BusForm;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.RewardForm;
import com.popcon.funding.service.FundingFormValidator.ValidFunding;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** [F] 펀딩 등록 입력 검사 */
class FundingFormValidatorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);
    private static final RewardForm REWARD = new RewardForm("  응원 굿즈 세트 ", null, 15000, 100, null);

    private static FundingForm form(String type, List<RewardForm> rewards, List<BusForm> buses, AdForm ad) {
        return new FundingForm(type, null, "  생일 응원 프로젝트  ", " 함께 축하해요 ", null, null, 1_000_000,
                NOW.plusDays(1), NOW.plusDays(15), rewards, buses, ad, null);
    }

    private static BusForm bus(LocalDateTime departure) {
        return new BusForm("부산 → 고척 1호차", "부산역 광장", departure, null, 45, 20);
    }

    @Test
    void 정상_입력은_공백을_지우고_1인_한도_기본값을_채운다() {
        ValidFunding valid = FundingFormValidator.validate(form("GOODS", List.of(REWARD), null, null), NOW);

        assertThat(valid.title()).isEqualTo("생일 응원 프로젝트");
        assertThat(valid.summary()).isEqualTo("함께 축하해요");
        assertThat(valid.rewards()).singleElement().satisfies(reward -> {
            assertThat(reward.name()).isEqualTo("응원 굿즈 세트");
            assertThat(reward.maxPerMember()).isEqualTo(FundingFormValidator.DEFAULT_MAX_PER_MEMBER);
        });
        assertThat(valid.buses()).isEmpty();
        assertThat(valid.ad()).isNull();
    }

    @Test
    void 리워드가_없으면_막는다() {
        assertThatThrownBy(() -> FundingFormValidator.validate(form("GOODS", List.of(), null, null), NOW))
                .isInstanceOf(FundingException.class).hasMessageContaining("리워드를 하나 이상");
    }

    @Test
    void 이미_끝난_기간이나_너무_긴_기간은_막는다() {
        FundingForm ended = new FundingForm("GOODS", null, "제목", null, null, null, 1000,
                NOW.minusDays(3), NOW.minusDays(1), List.of(REWARD), null, null, null);
        FundingForm tooLong = new FundingForm("GOODS", null, "제목", null, null, null, 1000,
                NOW, NOW.plusDays(120), List.of(REWARD), null, null, null);

        assertThatThrownBy(() -> FundingFormValidator.validate(ended, NOW)).hasMessageContaining("이미 지났어요");
        assertThatThrownBy(() -> FundingFormValidator.validate(tooLong, NOW)).hasMessageContaining("최대");
    }

    @Test
    void 팬_버스는_버스가_필요하고_모집이_끝난_뒤_출발해야_한다() {
        assertThatThrownBy(() -> FundingFormValidator.validate(form("BUS", List.of(REWARD), List.of(), null), NOW))
                .hasMessageContaining("버스를 하나 이상");
        assertThatThrownBy(() -> FundingFormValidator.validate(
                form("BUS", List.of(REWARD), List.of(bus(NOW.plusDays(2))), null), NOW))
                .hasMessageContaining("모집이 끝난 뒤");

        ValidFunding valid = FundingFormValidator.validate(
                form("BUS", List.of(REWARD), List.of(bus(NOW.plusDays(20))), null), NOW);
        assertThat(valid.buses()).singleElement().satisfies(b -> assertThat(b.minPassengers()).isEqualTo(20));
    }

    @Test
    void 버스_펀딩이_아니면_버스를_받지_않는다() {
        assertThatThrownBy(() -> FundingFormValidator.validate(
                form("GOODS", List.of(REWARD), List.of(bus(NOW.plusDays(20))), null), NOW))
                .hasMessageContaining("팬 버스 펀딩에서만");
    }

    @Test
    void 응원_광고는_게재_정보가_필요하다() {
        assertThatThrownBy(() -> FundingFormValidator.validate(form("AD", List.of(REWARD), null, null), NOW))
                .hasMessageContaining("광고 게재 정보");

        AdForm ad = new AdForm(" 2호선 삼성역 ", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 14), null);
        assertThat(FundingFormValidator.validate(form("AD", List.of(REWARD), null, ad), NOW).ad().adPlace())
                .isEqualTo("2호선 삼성역");
    }

    @Test
    void 이미지_주소는_http_https만_받는다() {
        FundingForm script = new FundingForm("GOODS", null, "제목", null, null, "javascript:alert(1)", 1000,
                NOW, NOW.plusDays(5), List.of(REWARD), null, null, null);

        assertThatThrownBy(() -> FundingFormValidator.validate(script, NOW)).hasMessageContaining("https://");
    }

    @Test
    void 직접_올린_대표_이미지와_시안_경로도_받는다() {
        String uploaded = "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png";
        FundingForm withImage = new FundingForm("AD", null, "제목", null, null, uploaded, 1000,
                NOW, NOW.plusDays(5), List.of(REWARD), null,
                new AdForm("2호선 삼성역", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 14), uploaded), null);

        ValidFunding valid = FundingFormValidator.validate(withImage, NOW);

        assertThat(valid.imageUrl()).isEqualTo(uploaded);
        assertThat(valid.ad().designUrl()).isEqualTo(uploaded);
    }

    @Test
    void 리워드_금액과_1인_한도_범위를_검사한다() {
        RewardForm free = new RewardForm("무료", null, 0, 10, 1);
        RewardForm tooMany = new RewardForm("굿즈", null, 1000, 10, 50);

        assertThatThrownBy(() -> FundingFormValidator.validate(form("GOODS", List.of(free), null, null), NOW))
                .hasMessageContaining("리워드 금액");
        assertThatThrownBy(() -> FundingFormValidator.validate(form("GOODS", List.of(tooMany), null, null), NOW))
                .hasMessageContaining("1인 최대 수량");
    }
}
