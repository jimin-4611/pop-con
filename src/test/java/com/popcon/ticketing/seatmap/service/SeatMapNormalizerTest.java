package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.seatmap.ai.SeatMapReading;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.FacilityType;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.FrontEdge;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Grade;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Numbering;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.Section;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse.SectionKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-02] 모델 출력 정규화: 범위 자르기, 열 길이 맞추기, 상자 바로잡기, 좌석 수 상한 */
class SeatMapNormalizerTest {

    private static SeatMapReading.Section seats(String name, int rows, List<Integer> rowSeats) {
        return numbered(name, rows, rowSeats, List.of(), "1", "LTR");
    }

    private static SeatMapReading.Section numbered(String name, int rows, List<Integer> rowSeats,
                                                   List<Integer> seatStarts, String firstRowLabel, String numbering) {
        return new SeatMapReading.Section("SEATS", "1층", name, "R석", rows, rowSeats, seatStarts, firstRowLabel, "TOP",
                numbering, 0.1, 0.2, 0.3, 0.4, 0);
    }

    private static SeatMapReading reading(List<SeatMapReading.Section> sections) {
        return new SeatMapReading(true, "읽었어요.", new SeatMapReading.Stage(true, 0.3, 0.02, 0.7, 0.08),
                List.of(new SeatMapReading.Grade("VIP석"), new SeatMapReading.Grade("R석")), sections, List.of());
    }

    private static int totalSeats(SeatMapAnalysisResponse response) {
        return response.sections().stream().mapToInt(Section::seatCount).sum();
    }

    @Test
    void 배치도가_아니면_빈_목록과_안내를_그대로_돌려준다() {
        var raw = new SeatMapReading(false, "고양이 사진이에요.", null, null, null, null);

        var result = SeatMapNormalizer.normalize(raw);

        assertThat(result.seatMap()).isFalse();
        assertThat(result.note()).isEqualTo("고양이 사진이에요.");
        assertThat(result.sections()).isEmpty();
        assertThat(result.grades()).isEmpty();
        assertThat(result.facilities()).isEmpty();
        assertThat(result.stage().found()).isFalse();
    }

    @Test
    void 배치도라고_했지만_구역이_없으면_배치도가_아닌_것으로_본다() {
        var result = SeatMapNormalizer.normalize(new SeatMapReading(true, " ", null, List.of(), List.of(), List.of()));

        assertThat(result.seatMap()).isFalse();
        assertThat(result.note()).isEqualTo(SeatMapNormalizer.NOT_A_SEAT_MAP_NOTE);
    }

    @Test
    void 열_좌석_목록이_짧으면_마지막_열_값으로_채우고_길면_자른다() {
        var result = SeatMapNormalizer.normalize(reading(List.of(
                seats("A구역", 5, List.of(10, 11, 12)),
                seats("B구역", 2, List.of(8, 8, 9, 9)))));

        assertThat(result.sections().get(0).rows()).isEqualTo(5);
        assertThat(result.sections().get(0).rowSeats()).containsExactly(10, 11, 12, 12, 12);
        assertThat(result.sections().get(1).rows()).isEqualTo(2);
        assertThat(result.sections().get(1).rowSeats()).containsExactly(8, 8);
    }

    @Test
    void 열_수가_없으면_목록_길이를_쓰고_둘_다_없으면_한_열_한_석() {
        var result = SeatMapNormalizer.normalize(reading(List.of(
                seats("A구역", 0, List.of(6, 7)),
                seats("B구역", 0, null))));

        assertThat(result.sections().get(0).rowSeats()).containsExactly(6, 7);
        assertThat(result.sections().get(1).rows()).isEqualTo(1);
        assertThat(result.sections().get(1).rowSeats()).containsExactly(1);
    }

    @Test
    void 열_수와_열당_좌석_수를_상한으로_자른다() {
        List<Integer> huge = new ArrayList<>(Collections.nCopies(90, 500));
        huge.set(0, 0);
        huge.set(1, null);

        Section section = SeatMapNormalizer.normalize(reading(List.of(seats("A구역", 200, huge)))).sections().get(0);

        assertThat(section.rows()).isEqualTo(SeatMapNormalizer.MAX_ROWS);
        assertThat(section.rowSeats()).hasSize(SeatMapNormalizer.MAX_ROWS);
        assertThat(section.rowSeats().get(0)).isEqualTo(1);
        assertThat(section.rowSeats().get(1)).isEqualTo(1);
        assertThat(section.rowSeats().get(2)).isEqualTo(SeatMapNormalizer.MAX_SEATS_PER_ROW);
    }

    @Test
    void 구역은_60개까지만_남긴다() {
        var sections = IntStream.range(0, 75).mapToObj(i -> seats("구역" + i, 1, List.of(2))).toList();

        assertThat(SeatMapNormalizer.normalize(reading(sections)).sections()).hasSize(SeatMapNormalizer.MAX_SECTIONS);
    }

    @Test
    void 좌석이_상한을_넘으면_큰_구역의_뒤쪽_열부터_빼고_안내에_적는다() {
        var big = seats("큰구역", 60, Collections.nCopies(60, 80));      // 4800석
        var small = seats("작은구역", 10, Collections.nCopies(10, 50));  // 500석

        var result = SeatMapNormalizer.normalize(reading(List.of(big, small)));

        assertThat(totalSeats(result)).isLessThanOrEqualTo(Policy.SEAT_MAP_MAX_SEATS);
        assertThat(totalSeats(result)).isGreaterThan(Policy.SEAT_MAP_MAX_SEATS - SeatMapNormalizer.MAX_SEATS_PER_ROW);
        assertThat(result.sections().get(0).rows()).isEqualTo(56);
        assertThat(result.sections().get(1).rows()).isEqualTo(10);
        result.sections().forEach(s -> assertThat(s.rowSeats()).hasSize(s.rows()));
        result.sections().forEach(s -> assertThat(s.seatStarts()).hasSize(s.rows()));
        assertThat(result.note()).isEqualTo("읽었어요. " + SeatMapNormalizer.TRIMMED_NOTE);
    }

    @Test
    void 최대_입력도_좌석_상한_안으로_줄이고_구역마다_한_열은_남긴다() {
        var sections = IntStream.range(0, 60)
                .mapToObj(i -> seats("구역" + i, 60, Collections.nCopies(60, 80))).toList();

        var result = SeatMapNormalizer.normalize(reading(sections));

        assertThat(totalSeats(result)).isLessThanOrEqualTo(Policy.SEAT_MAP_MAX_SEATS);
        assertThat(result.sections()).allSatisfy(s -> assertThat(s.rows()).isGreaterThanOrEqualTo(1));
    }

    @Test
    void 뒤집힌_상자와_범위_밖_좌표를_바로잡는다() {
        var flipped = new SeatMapReading.Section("SEATS", "", "A구역", "R석", 1, List.of(3), List.of(1), "1", "TOP",
                "LTR", 1.4, 0.9, -0.2, 0.1, 0);
        var stage = new SeatMapReading.Stage(true, 0.8, 0.2, 0.2, Double.NaN);
        var facility = new SeatMapReading.Facility("EXIT", "", 0.5, 0.5, 0.5, 0.5);

        var result = SeatMapNormalizer.normalize(new SeatMapReading(true, "", stage, List.of(),
                List.of(flipped), List.of(facility)));

        Section section = result.sections().get(0);
        assertThat(section.left()).isEqualTo(0.0);
        assertThat(section.right()).isEqualTo(1.0);
        assertThat(section.top()).isEqualTo(0.1);
        assertThat(section.bottom()).isEqualTo(0.9);
        assertThat(result.stage().left()).isEqualTo(0.2);
        assertThat(result.stage().right()).isEqualTo(0.8);
        assertThat(result.stage().top()).isEqualTo(0.0);
        assertThat(result.stage().bottom()).isEqualTo(0.2);
        var exit = result.facilities().get(0);
        assertThat(exit.right() - exit.left()).isGreaterThanOrEqualTo(SeatMapNormalizer.MIN_BOX - 1e-9);
        assertThat(exit.bottom()).isGreaterThan(exit.top());
    }

    @Test
    void 모르는_값은_안전한_기본값으로_빈_이름은_채운다() {
        var odd = new SeatMapReading.Section("TABLE", null, " ", "", 2, List.of(4, 4), null, "가", "DIAGONAL",
                "SPIRAL", 0.1, 0.1, 0.2, 0.2, 99);
        var standing = new SeatMapReading.Section("standing", "", "스탠딩", "", 7, List.of(9), List.of(5), "A", "bottom",
                null, 0.3, 0.3, 0.6, 0.6, 1500);
        var facility = new SeatMapReading.Facility("ELEVATOR", " ", 0, 0, 0.1, 0.1);

        var result = SeatMapNormalizer.normalize(new SeatMapReading(true, null, null, null,
                List.of(odd, standing), List.of(facility)));

        Section first = result.sections().get(0);
        assertThat(first.kind()).isEqualTo(SectionKind.SEATS);
        assertThat(first.name()).isEqualTo("구역1");
        assertThat(first.floor()).isEmpty();
        assertThat(first.gradeName()).isEqualTo(SeatMapNormalizer.DEFAULT_GRADE);
        assertThat(first.firstRowLabel()).isEqualTo("1");
        assertThat(first.frontEdge()).isEqualTo(FrontEdge.TOP);
        assertThat(first.numbering()).isEqualTo(Numbering.LTR);
        assertThat(first.seatStarts()).containsExactly(1, 1);
        assertThat(first.capacity()).isZero();

        Section second = result.sections().get(1);
        assertThat(second.kind()).isEqualTo(SectionKind.STANDING);
        assertThat(second.rows()).isZero();
        assertThat(second.rowSeats()).isEmpty();
        assertThat(second.seatStarts()).isEmpty();
        assertThat(second.capacity()).isEqualTo(1500);
        assertThat(second.firstRowLabel()).isEqualTo("A");
        assertThat(second.frontEdge()).isEqualTo(FrontEdge.BOTTOM);

        assertThat(result.facilities().get(0).type()).isEqualTo(FacilityType.WALL);
        assertThat(result.facilities().get(0).name()).isEqualTo("벽");
        assertThat(result.stage().found()).isFalse();
        assertThat(result.note()).isEmpty();
    }

    @Test
    void 구역이_쓰는_등급을_범례_등급_뒤에_더한다() {
        var result = SeatMapNormalizer.normalize(reading(List.of(
                seats("A구역", 1, List.of(2)),
                new SeatMapReading.Section("SEATS", "", "B구역", "S석", 1, List.of(2), List.of(1), "1", "TOP", "LTR",
                        0, 0, 0.1, 0.1, 0))));

        assertThat(result.grades()).containsExactly(new Grade("VIP석"), new Grade("R석"), new Grade("S석"));
    }

    @Test
    void 이름은_가장_긴_열_이름과_좌석_번호로도_좌석_이름_50자_안에_들도록_자른다() {
        var longNames = new SeatMapReading.Section("SEATS", "아주아주아주긴층이름입니다", "아주아주아주아주아주긴구역이름입니다요",
                "아주아주아주긴등급이름석", 60, Collections.nCopies(60, 80), Collections.nCopies(60, 999), "999", "TOP", "LTR",
                0, 0, 0.5, 0.5, 0);

        Section section = SeatMapNormalizer.normalize(reading(List.of(longNames))).sections().get(0);

        assertThat(section.firstRowLabel()).isEqualTo("999");
        assertThat(section.seatStarts()).containsOnly(999);
        // 마지막 열 999+59=1058열, 마지막 좌석 999+79=1078번
        String seatName = section.gradeName() + " " + section.floor() + " " + section.name() + " 1058열 1078번";
        assertThat(seatName.length()).isLessThanOrEqualTo(50);
    }

    @Test
    void 첫_좌석_번호는_열_수에_맞춰_마지막_값으로_채우고_1부터_999로_자른다() {
        var result = SeatMapNormalizer.normalize(reading(List.of(
                numbered("A구역", 6, List.of(9, 9, 9, 11, 11, 13), Arrays.asList(5, 0, null, 1500), "1", "LTR"),
                numbered("B구역", 2, List.of(17, 19), List.of(15, 14, 13), "4", "LTR"),
                numbered("C구역", 3, List.of(9, 9, 9), null, "1", "LTR"))));

        assertThat(result.sections().get(0).seatStarts()).containsExactly(5, 1, 1, 999, 999, 999);
        assertThat(result.sections().get(1).seatStarts()).containsExactly(15, 14);
        assertThat(result.sections().get(2).seatStarts()).containsExactly(1, 1, 1);
    }

    @Test
    void 열_이름_시작값은_규칙에_맞으면_그대로_두고_아니면_종류에_따라_1이나_A로_돌린다() {
        List<String> raw = Arrays.asList("4", " c ", "AB", "4열", "999", "1000", "04", "0", "ABC", "A1", "가", "", null);
        var sections = IntStream.range(0, raw.size())
                .mapToObj(i -> numbered("구역" + i, 1, List.of(3), List.of(1), raw.get(i), "LTR")).toList();

        var labels = SeatMapNormalizer.normalize(reading(sections)).sections().stream()
                .map(Section::firstRowLabel).toList();

        assertThat(labels).containsExactly("4", "C", "AB", "4", "999", "1", "1", "1", "A", "A", "1", "1", "1");
    }

    @Test
    void 번호_방향은_RTL만_따르고_모르는_값은_LTR() {
        var result = SeatMapNormalizer.normalize(reading(List.of(
                numbered("A구역", 1, List.of(3), List.of(1), "1", "rtl"),
                numbered("B구역", 1, List.of(3), List.of(1), "1", "LTR"),
                numbered("C구역", 1, List.of(3), List.of(1), "1", "DOWN"),
                numbered("D구역", 1, List.of(3), List.of(1), "1", null))));

        assertThat(result.sections()).extracting(Section::numbering)
                .containsExactly(Numbering.RTL, Numbering.LTR, Numbering.LTR, Numbering.LTR);
    }

    @Test
    void 좌석_상한으로_뒤쪽_열을_빼면_그_열의_첫_좌석_번호도_뺀다() {
        List<Integer> starts = IntStream.rangeClosed(1, 60).boxed().toList();
        var big = numbered("큰구역", 60, Collections.nCopies(60, 80), starts, "1", "LTR");
        var small = seats("작은구역", 10, Collections.nCopies(10, 50));

        Section trimmed = SeatMapNormalizer.normalize(reading(List.of(big, small))).sections().get(0);

        assertThat(trimmed.rows()).isEqualTo(56);
        assertThat(trimmed.seatStarts()).isEqualTo(starts.subList(0, 56));
    }
}
