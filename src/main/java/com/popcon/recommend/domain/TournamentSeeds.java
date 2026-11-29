package com.popcon.recommend.domain;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * [R-08] 취향 월드컵 후보 고르기. 실제 진행 중·예정 행사(인기순 후보 묶음)에서
 * 카테고리를 돌아가며 하나씩 뽑아 여러 취향이 섞이게 하고, 대진 순서는 섞는다.
 */
public final class TournamentSeeds {

    private TournamentSeeds() {
    }

    /**
     * @param pool 후보 묶음 (인기순). 같은 행사가 두 번 있으면 한 번만 쓴다
     * @return size개 행사 ID (대진 순서). 후보가 모자라면 빈 목록
     */
    public static List<Long> pick(List<RecommendCandidate> pool, int size, Random random) {
        Map<String, Deque<Long>> byCategory = new LinkedHashMap<>();
        for (RecommendCandidate c : pool) {
            String key = c.getCategory() == null ? "" : c.getCategory().name();
            Deque<Long> queue = byCategory.computeIfAbsent(key, k -> new ArrayDeque<>());
            if (!queue.contains(c.getEventId())) queue.add(c.getEventId());
        }
        List<Long> chosen = new ArrayList<>();
        while (chosen.size() < size) {
            boolean added = false;
            for (Deque<Long> queue : byCategory.values()) {
                while (!queue.isEmpty() && chosen.size() < size) {
                    Long id = queue.poll();
                    if (!chosen.contains(id)) {
                        chosen.add(id);
                        added = true;
                        break;
                    }
                }
            }
            if (!added) break;
        }
        if (chosen.size() < size) return List.of();
        Collections.shuffle(chosen, random);
        return chosen;
    }
}
