package com.popcon.ticketbook.service;

import com.popcon.ticketbook.dto.TicketbookDtos.Entry;
import com.popcon.ticketbook.dto.TicketbookDtos.EntryStatus;
import com.popcon.ticketbook.dto.TicketbookDtos.Highlight;
import com.popcon.ticketbook.dto.TicketbookDtos.Place;
import com.popcon.ticketbook.dto.TicketbookDtos.RecapStats;
import com.popcon.ticketbook.dto.TicketbookDtos.Share;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * [H-04] 티켓북 칸으로 연말 결산을 계산한다 (DB 없이 계산만 하는 순수 함수).
 * 본 행사(VIEWED)만 센다. 관람 예정 행사는 빠진다. 연도·월은 티켓북과 같게 공연 시작 시각으로 나눈다.
 */
public final class RecapCalculator {

    /** 자주 간 장소·지역은 상위 몇 개까지 */
    static final int TOP_PLACES = 3;

    /**
     * 가장 많이 본 카테고리 → 결산 카드 별명.
     * TODO(확인 필요): 결산 문구는 설계서에 없다. 기획 확인 후 바꾼다
     */
    private static final Map<String, String> PERSONA = Map.of(
            "PERFORMANCE", "무대 앞자리의 단골 관객",
            "MOVIE", "스크린을 사랑한 시네필",
            "EXHIBITION", "전시장을 거니는 산책가",
            "POPUP", "줄 서는 것도 즐기는 팝업 헌터",
            "COLLAB_CAFE", "테마를 맛보는 콜라보카페 탐방러",
            "FESTIVAL", "축제를 찾아다니는 페스티벌 러버");
    static final String EMPTY_PERSONA = "첫 관람을 기다리는 예비 관객";

    private RecapCalculator() {
    }

    public static RecapStats compute(int year, List<Entry> entries, LocalDateTime now) {
        List<Entry> viewed = entries.stream()
                .filter(e -> e.status() == EntryStatus.VIEWED)
                .filter(e -> e.showStartsAt() != null)
                .sorted(Comparator.comparing(Entry::showStartsAt).thenComparingLong(Entry::eventId))
                .toList();

        int ticketCount = viewed.stream().mapToInt(Entry::ticketCount).sum();
        long totalSpent = viewed.stream().mapToLong(Entry::totalPrice).sum();

        List<Share> categories = shares(countBy(viewed, Entry::category), viewed.size());

        List<Integer> monthly = new ArrayList<>(Collections.nCopies(12, 0));
        for (Entry e : viewed) {
            int m = e.showStartsAt().getMonthValue() - 1;
            monthly.set(m, monthly.get(m) + 1);
        }
        Integer busiestMonth = null;
        for (int m = 0; m < 12; m++) {
            if (monthly.get(m) > 0 && (busiestMonth == null || monthly.get(m) > monthly.get(busiestMonth - 1))) {
                busiestMonth = m + 1;
            }
        }

        List<Integer> ratings = viewed.stream().map(Entry::rating).filter(Objects::nonNull).toList();
        Double average = ratings.isEmpty() ? null
                : Math.round(ratings.stream().mapToInt(Integer::intValue).average().orElse(0) * 10) / 10.0;

        String topCategory = categories.isEmpty() ? null : categories.get(0).name();
        String persona = topCategory == null ? EMPTY_PERSONA : PERSONA.getOrDefault(topCategory, "문화생활 탐험가");

        return new RecapStats(year, viewed.size(), ticketCount, totalSpent, categories,
                top(countBy(viewed, Entry::venueName)), top(countBy(viewed, Entry::regionName)), monthly,
                busiestMonth, viewed.isEmpty() ? null : highlight(viewed.get(0)),
                viewed.isEmpty() ? null : highlight(viewed.get(viewed.size() - 1)),
                ratings.size(), average, topCategory, persona, now);
    }

    private static Highlight highlight(Entry e) {
        return new Highlight(e.eventId(), e.title(), e.showStartsAt().toLocalDate());
    }

    /** 값별 개수. null·빈 값은 뺀다. 처음 나온 순서를 지킨다 (같은 개수면 먼저 본 것이 앞) */
    private static Map<String, Integer> countBy(List<Entry> entries, Function<Entry, String> key) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Entry e : entries) {
            String k = key.apply(e);
            if (k != null && !k.isBlank()) {
                counts.merge(k, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static List<Place> top(Map<String, Integer> counts) {
        return sortedByCount(counts).stream()
                .limit(TOP_PLACES)
                .map(en -> new Place(en.getKey(), en.getValue()))
                .toList();
    }

    /** 백분율은 최대 나머지 방식으로 합이 정확히 100이 되게 한다 */
    static List<Share> shares(Map<String, Integer> counts, int total) {
        if (total == 0 || counts.isEmpty()) {
            return List.of();
        }
        List<Map.Entry<String, Integer>> sorted = sortedByCount(counts);
        int countedTotal = sorted.stream().mapToInt(Map.Entry::getValue).sum();
        int[] percents = new int[sorted.size()];
        double[] remainders = new double[sorted.size()];
        int sum = 0;
        for (int i = 0; i < sorted.size(); i++) {
            double exact = sorted.get(i).getValue() * 100.0 / countedTotal;
            percents[i] = (int) Math.floor(exact);
            remainders[i] = exact - percents[i];
            sum += percents[i];
        }
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) order.add(i);
        order.sort((a, b) -> Double.compare(remainders[b], remainders[a]) != 0
                ? Double.compare(remainders[b], remainders[a]) : Integer.compare(a, b));
        for (int i = 0; sum < 100 && i < order.size(); i++, sum++) {
            percents[order.get(i)]++;
        }
        List<Share> result = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            result.add(new Share(sorted.get(i).getKey(), sorted.get(i).getValue(), percents[i]));
        }
        return result;
    }

    private static List<Map.Entry<String, Integer>> sortedByCount(Map<String, Integer> counts) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(counts.entrySet());
        // 안정 정렬: 같은 개수면 처음 나온 순서
        list.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        return list;
    }
}
