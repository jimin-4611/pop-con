package com.popcon.ticketbook.service;

import com.popcon.ticketbook.dto.TicketbookDtos.Entry;
import com.popcon.ticketbook.dto.TicketbookDtos.EntryStatus;
import com.popcon.ticketbook.dto.TicketbookDtos.RecapStats;
import com.popcon.ticketbook.dto.TicketbookDtos.Share;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [H-04] 연말 결산 계산 */
class RecapCalculatorTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 20, 12, 0);

    @Test
    void 본_행사만_세고_관람_예정은_뺀다() {
        RecapStats stats = RecapCalculator.compute(2026, List.of(
                entry(1, "EXHIBITION", "A관", "서울", LocalDateTime.of(2026, 3, 1, 14, 0), 2, 30000, 5, EntryStatus.VIEWED),
                entry(2, "EXHIBITION", "A관", "서울", LocalDateTime.of(2026, 3, 20, 14, 0), 1, 15000, null, EntryStatus.VIEWED),
                entry(3, "PERFORMANCE", "B홀", "부산", LocalDateTime.of(2026, 7, 5, 19, 0), 1, 99000, 4, EntryStatus.VIEWED),
                entry(4, "POPUP", "C", "서울", LocalDateTime.of(2026, 12, 30, 11, 0), 2, 0, null, EntryStatus.UPCOMING)),
                NOW);

        assertThat(stats.viewCount()).isEqualTo(3);
        assertThat(stats.ticketCount()).isEqualTo(4);
        assertThat(stats.totalSpent()).isEqualTo(144000);
        assertThat(stats.topCategory()).isEqualTo("EXHIBITION");
        assertThat(stats.persona()).contains("전시");
        assertThat(stats.categories()).extracting(Share::name).containsExactly("EXHIBITION", "PERFORMANCE");
        assertThat(stats.categories()).extracting(Share::percent).containsExactly(67, 33);
        assertThat(stats.topVenues().get(0).name()).isEqualTo("A관");
        assertThat(stats.topVenues().get(0).count()).isEqualTo(2);
        assertThat(stats.topRegions().get(0).name()).isEqualTo("서울");
        assertThat(stats.monthly().get(2)).isEqualTo(2);
        assertThat(stats.monthly().get(6)).isEqualTo(1);
        assertThat(stats.monthly().get(11)).isZero();
        assertThat(stats.busiestMonth()).isEqualTo(3);
        assertThat(stats.firstView().date()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(stats.lastView().eventId()).isEqualTo(3);
        assertThat(stats.ratedCount()).isEqualTo(2);
        assertThat(stats.averageRating()).isEqualTo(4.5);
    }

    @Test
    void 본_행사가_없으면_빈_결산() {
        RecapStats stats = RecapCalculator.compute(2026, List.of(), NOW);

        assertThat(stats.viewCount()).isZero();
        assertThat(stats.categories()).isEmpty();
        assertThat(stats.busiestMonth()).isNull();
        assertThat(stats.firstView()).isNull();
        assertThat(stats.averageRating()).isNull();
        assertThat(stats.persona()).isEqualTo(RecapCalculator.EMPTY_PERSONA);
        assertThat(stats.monthly()).hasSize(12).containsOnly(0);
    }

    @Test
    void 백분율_합은_항상_100() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("A", 1);
        counts.put("B", 1);
        counts.put("C", 1);

        List<Share> shares = RecapCalculator.shares(counts, 3);

        assertThat(shares.stream().mapToInt(Share::percent).sum()).isEqualTo(100);
        assertThat(shares).extracting(Share::percent).containsExactly(34, 33, 33);
    }

    @Test
    void 자주_간_장소는_세_곳까지() {
        RecapStats stats = RecapCalculator.compute(2026, List.of(
                entry(1, "MOVIE", "가", null, LocalDateTime.of(2026, 1, 1, 10, 0), 1, 0, null, EntryStatus.VIEWED),
                entry(2, "MOVIE", "나", null, LocalDateTime.of(2026, 1, 2, 10, 0), 1, 0, null, EntryStatus.VIEWED),
                entry(3, "MOVIE", "다", null, LocalDateTime.of(2026, 1, 3, 10, 0), 1, 0, null, EntryStatus.VIEWED),
                entry(4, "MOVIE", "라", null, LocalDateTime.of(2026, 1, 4, 10, 0), 1, 0, null, EntryStatus.VIEWED)),
                NOW);

        assertThat(stats.topVenues()).hasSize(RecapCalculator.TOP_PLACES);
        assertThat(stats.topRegions()).isEmpty();
    }

    static Entry entry(long eventId, String category, String venue, String region, LocalDateTime startsAt,
                       int tickets, long price, Integer rating, EntryStatus status) {
        return new Entry(eventId, "행사" + eventId, category, null, null, venue, region, startsAt, tickets,
                "A1", price, status, false, startsAt, rating, null, status == EntryStatus.VIEWED, null);
    }
}
