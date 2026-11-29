package com.popcon.waitlist.service;

import com.popcon.common.constant.Policy;
import com.popcon.waitlist.dto.WaitlistDtos.Tier;
import com.popcon.waitlist.mapper.WaitlistMapper.TierCount;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/** [W-01][W-03][W-07] DB 없이 판단하는 대기열 규칙 (단위 테스트 대상) */
public final class WaitlistRules {
    private WaitlistRules() {
    }

    /** 반환 좌석 후보 (가격 = 등급) */
    public record SeatCandidate(long seatId, int price) {}

    /** 공통 규칙 3: 선택 가능 좌석도, 선점(결제 진행) 중인 좌석도 없을 때만 매진. 구매권으로 잡힌 좌석은 매진을 막지 않는다 */
    public static Tier tier(TierCount count) {
        return new Tier(count.price(), count.total(), count.available(), count.holding(), count.offered(),
                count.available() == 0 && count.holding() == 0);
    }

    /**
     * 공통 규칙 3: 신청하려는 등급 중 매진이 아닌 등급이 있으면 그 이유. 모두 매진이면 null.
     * TODO(확인 필요): 구매권(대기자·당첨자)으로 잡힌 HOLD는 "결제 진행 중"으로 보지 않았다 (30분 동안 신청을 막지 않게)
     */
    public static String soldOutBlockReason(Collection<Tier> targets) {
        if (targets.isEmpty()) return "신청할 등급이 없어요.";
        int available = targets.stream().mapToInt(Tier::available).sum();
        if (available > 0) return "아직 예매할 수 있는 좌석이 " + available + "석 있어요. 바로 예매해 주세요.";
        int holding = targets.stream().mapToInt(Tier::holding).sum();
        if (holding > 0) return "결제 진행 중 " + holding + "석이 있어요. 매진된 뒤에 대기 신청할 수 있어요.";
        return null;
    }

    /**
     * [W-03] 대기자 한 명에게 줄 좌석. 원하는 등급(비면 모든 등급)의 좌석으로 qty석을 다 채울 수 있을 때만 준다.
     * 좌석은 seat_id 오름차순으로 고른다. 못 채우면 null (그 대기자는 순번을 유지하고 다음 대기자를 본다).
     * TODO(확인 필요): 요청 매수보다 적게 나누어 주는(부분 배정) 정책은 쓰지 않았다
     */
    public static List<Long> pickSeats(List<SeatCandidate> remaining, Set<Integer> prices, int qty) {
        if (qty <= 0) return null;
        List<Long> picked = new ArrayList<>(qty);
        for (SeatCandidate seat : remaining.stream()
                .sorted((a, b) -> Long.compare(a.seatId(), b.seatId())).toList()) {
            if (!prices.isEmpty() && !prices.contains(seat.price())) continue;
            picked.add(seat.seatId());
            if (picked.size() == qty) return picked;
        }
        return null;
    }

    /** [W-07] 23~08시에 발급한 구매권은 만료 제재 집계에서 뺀다 */
    public static boolean isSanctionExcludedHour(int hour) {
        return hour >= Policy.OFFER_SANCTION_EXCLUDE_FROM_HOUR || hour < Policy.OFFER_SANCTION_EXCLUDE_TO_HOUR;
    }

    /** [W-07] 최근 만료 횟수가 기준 이상이면 제재 */
    public static boolean shouldBan(int recentExpiries) {
        return recentExpiries >= Policy.OFFER_EXPIRY_SANCTION_COUNT;
    }
}
