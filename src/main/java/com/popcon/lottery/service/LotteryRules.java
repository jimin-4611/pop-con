package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.lottery.dto.LotteryDtos.LotteryForm;
import com.popcon.lottery.mapper.LotteryMapper.DrawSeat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** [L] DB 없이 판단하는 추첨 규칙 (단위 테스트 대상) */
public final class LotteryRules {
    private LotteryRules() {
    }

    /** 추첨에 넣을 응모. prices는 희망 순위 순서 */
    public record DrawEntry(long entryId, long memberId, int qty, List<Integer> prices) {}

    /** 저장된 상태 + 시각으로 화면용 단계를 정한다 (READY·OPEN·CLOSED는 시각으로만 바뀐다) */
    public static String phase(String status, LocalDateTime entryOpensAt, LocalDateTime entryClosesAt,
                               LocalDateTime now) {
        return switch (status) {
            case "CANCELLED", "DRAWN", "COMPLETED" -> status;
            default -> now.isBefore(entryOpensAt) ? "READY" : now.isBefore(entryClosesAt) ? "OPEN" : "CLOSED";
        };
    }

    /**
     * 추첨 설정 검사. 문제가 있으면 사용자에게 보여 줄 문장, 없으면 null.
     * 응모 시작 &lt; 응모 마감 ≤ 추첨, 추첨은 지금 이후, 당첨 결제 기한(추첨 + 24시간)은 공연 시작 전,
     * 응모 매수는 1~2매이면서 행사 1인 한도 이내.
     * TODO(확인 필요): 추첨 시각과 티켓팅 판매 기간(booking_opens_at~closes_at)의 관계는 설계서 확인. 지금은 묻지 않는다
     */
    public static String validate(LotteryForm form, LocalDateTime now, LocalDateTime showStartsAt, int maxPerMember) {
        if (form == null || form.entryOpensAt() == null || form.entryClosesAt() == null || form.drawAt() == null) {
            return "응모 시작·마감 시각과 추첨 시각을 모두 입력해 주세요.";
        }
        if (!form.entryOpensAt().isBefore(form.entryClosesAt())) return "응모 마감은 응모 시작보다 뒤여야 해요.";
        if (form.drawAt().isBefore(form.entryClosesAt())) return "추첨 시각은 응모 마감 이후여야 해요.";
        if (!form.drawAt().isAfter(now)) return "추첨 시각은 지금 이후여야 해요.";
        if (form.drawAt().plusHours(Policy.LOTTERY_PAY_HOURS).isAfter(showStartsAt)) {
            return "당첨 결제 기한(추첨 후 " + Policy.LOTTERY_PAY_HOURS + "시간)이 공연 시작 전에 끝나도록 추첨 시각을 정해 주세요.";
        }
        int maxQty = form.maxQty() == null ? Policy.LOTTERY_MAX_QTY : form.maxQty();
        if (maxQty < Policy.LOTTERY_MIN_QTY || maxQty > Policy.LOTTERY_MAX_QTY) {
            return "1인 응모 매수는 " + Policy.LOTTERY_MIN_QTY + "~" + Policy.LOTTERY_MAX_QTY + "매로 정해 주세요.";
        }
        if (maxQty > maxPerMember) return "1인 응모 매수는 행사 1인 한도(" + maxPerMember + "매)를 넘을 수 없어요.";
        return null;
    }

    /**
     * 추첨. 응모 순서를 무작위로 섞고, 차례대로 희망 순위가 높은 등급부터 응모 매수만큼 좌석이 남아 있으면 당첨.
     * 한 응모는 한 등급에서만 받는다. 같은 줄의 붙은 좌석(연석)을 먼저 고르고, 없으면 앞 좌석부터.
     * TODO(확인 필요): 매수를 다 못 채울 때 일부만 당첨시키는 정책, 다음 등급으로 섞어 주는 정책은 쓰지 않았다
     *
     * @return 당첨 응모 ID → 배정 좌석 ID (당첨 순서)
     */
    public static Map<Long, List<Long>> draw(List<DrawEntry> entries, List<DrawSeat> seats, Random random) {
        List<DrawEntry> order = new ArrayList<>(entries);
        order.sort(Comparator.comparingLong(DrawEntry::entryId));
        Collections.shuffle(order, random);

        Map<Integer, List<DrawSeat>> pools = new HashMap<>();
        for (DrawSeat seat : seats) pools.computeIfAbsent(seat.price(), price -> new ArrayList<>()).add(seat);
        Comparator<DrawSeat> position = Comparator.comparingInt(DrawSeat::gridRow)
                .thenComparingInt(DrawSeat::gridColumn).thenComparingLong(DrawSeat::seatId);
        pools.values().forEach(pool -> pool.sort(position));

        Map<Long, List<Long>> winners = new LinkedHashMap<>();
        for (DrawEntry entry : order) {
            for (int price : entry.prices()) {
                List<DrawSeat> pool = pools.get(price);
                if (pool == null || pool.size() < entry.qty()) continue;
                List<DrawSeat> picked = pickTogether(pool, entry.qty());
                pool.removeAll(picked);
                winners.put(entry.entryId(), picked.stream().map(DrawSeat::seatId).sorted().toList());
                break;
            }
        }
        return winners;
    }

    /** 위치순으로 정렬된 좌석에서 같은 줄에 붙은 qty석을 찾는다. 없으면 앞에서부터 qty석 */
    static List<DrawSeat> pickTogether(List<DrawSeat> sortedPool, int qty) {
        for (int i = 0; i + qty <= sortedPool.size(); i++) {
            boolean together = true;
            for (int k = 1; k < qty && together; k++) {
                DrawSeat prev = sortedPool.get(i + k - 1);
                DrawSeat next = sortedPool.get(i + k);
                together = prev.gridRow() == next.gridRow() && prev.gridColumn() + 1 == next.gridColumn();
            }
            if (together) return List.copyOf(sortedPool.subList(i, i + qty));
        }
        return List.copyOf(sortedPool.subList(0, qty));
    }
}
