package com.popcon.ticketing.domain;

import com.popcon.common.constant.Policy;

import java.util.List;
import java.util.Objects;

/**
 * [T-18] 대기실 입장 속도를 서버 부하로 정한다 (AIMD).
 * 모든 서버가 여유롭고 줄 선 사람이 있으면 조금씩 올리고, 서버 절반 이상이 과부하면 절반으로 줄인다.
 * 일부 서버만 느리면(재시작 직후 등) 올리지 않고 유지한다. 한 번 줄인 뒤에는 측정 구간이 지날 때까지 다시 줄이지 않는다.
 * 좌석 조회·선점은 입장한 뒤 몇 초 뒤에 몰리므로, 올릴 때는 천천히 내릴 때는 크게 바꾼다.
 */
public final class AdmissionRatePolicy {
    public enum Verdict { OVERLOADED, BUSY, HEALTHY, NO_REPORT, FIXED }

    public record Decision(int rate, Verdict verdict, String reason) {}

    /** 회차 하나가 intervalMillis마다 batch명씩 들여보낸다 */
    public record Pace(int batch, long intervalMillis) {}

    private AdmissionRatePolicy() {}

    /**
     * 전체 속도(명/초)를 회차들에 나눈다. 회차마다 내림하므로 합이 속도를 넘지 않는다.
     * 한 명도 안 돌아가는 회차는 1명씩 들여보내는 대신 간격을 늘린다 (회차가 많을 때 속도를 넘지 않게)
     */
    public static Pace pace(int rate, int rooms) {
        long base = Policy.WAITING_ROOM_ADMIT_INTERVAL_MILLIS;
        long perBaseTimesRooms = (long) clamp(rate) * base;
        long roomsTimesSecond = 1_000L * Math.max(1, rooms);
        int batch = (int) (perBaseTimesRooms / roomsTimesSecond);
        if (batch >= 1) return new Pace(batch, base);
        return new Pace(1, base * Math.ceilDiv(roomsTimesSecond, perBaseTimesRooms));
    }

    /** sinceDecreaseMillis: 마지막으로 속도를 낮춘 뒤 지난 시간 */
    public static Decision next(int currentRate, List<ServerLoad> loads, boolean demand, long idleMillis,
                                long sinceDecreaseMillis) {
        int rate = clamp(currentRate);
        if (loads.isEmpty()) return new Decision(rate, Verdict.NO_REPORT, "부하 보고 없음");

        List<String> overloads = loads.stream().map(AdmissionRatePolicy::overloadReason).filter(Objects::nonNull).toList();
        if (overloads.size() * 2 >= loads.size()) {
            String reason = overloads.get(0) + (overloads.size() > 1 ? " 외 " + (overloads.size() - 1) + "대" : "");
            if (sinceDecreaseMillis < Policy.ADMISSION_DECREASE_COOLDOWN_MILLIS) {
                return new Decision(rate, Verdict.OVERLOADED, "방금 낮춤, 유지: " + reason);
            }
            // 줄 선 사람이 없을 때는 시작값 아래로 내리지 않는다 (다음 몰림이 최저 속도에서 시작하지 않게)
            int floor = demand ? Policy.ADMISSION_RATE_MIN : Math.min(rate, Policy.ADMISSION_RATE_START);
            int lowered = Math.max(floor, clamp((int) Math.floor(rate * Policy.ADMISSION_RATE_DECREASE)));
            return new Decision(lowered, Verdict.OVERLOADED, reason);
        }
        if (!overloads.isEmpty()) {
            return new Decision(rate, Verdict.BUSY, "유지: 일부 서버만 과부하 (" + overloads.get(0) + ")");
        }
        boolean healthy = loads.stream().allMatch(AdmissionRatePolicy::healthy);
        Verdict verdict = healthy ? Verdict.HEALTHY : Verdict.BUSY;
        if (!demand) {
            boolean reset = idleMillis >= Policy.ADMISSION_IDLE_RESET_SECONDS * 1_000L;
            return new Decision(reset ? Policy.ADMISSION_RATE_START : rate, verdict, reset ? "대기 없음: 시작값으로" : "대기 없음");
        }
        if (!healthy) return new Decision(rate, verdict, "유지: " + busiest(loads));
        return new Decision(clamp(rate + Policy.ADMISSION_RATE_STEP), verdict, "여유: " + busiest(loads));
    }

    /** 이 서버가 과부하인 이유. 아니면 null */
    private static String overloadReason(ServerLoad load) {
        if (latencyTrusted(load) && load.p95Millis() >= Policy.SERVER_LOAD_OVERLOAD_P95_MILLIS) {
            return load.instanceId() + " p95 " + load.p95Millis() + "ms";
        }
        if (load.dbWaiting() >= Policy.SERVER_LOAD_OVERLOAD_DB_WAITING) {
            return load.instanceId() + " DB 커넥션 대기 " + load.dbWaiting();
        }
        if (load.cpu() >= Policy.SERVER_LOAD_OVERLOAD_CPU) {
            return load.instanceId() + " CPU " + Math.round(load.cpu() * 100) + "%";
        }
        return null;
    }

    private static boolean healthy(ServerLoad load) {
        return (!latencyTrusted(load) || load.p95Millis() <= Policy.SERVER_LOAD_HEALTHY_P95_MILLIS)
                && load.dbWaiting() == 0
                && load.cpu() < Policy.SERVER_LOAD_HEALTHY_CPU;
    }

    private static boolean latencyTrusted(ServerLoad load) {
        return load.requests() >= Policy.SERVER_LOAD_MIN_REQUESTS;
    }

    private static String busiest(List<ServerLoad> loads) {
        ServerLoad worst = loads.stream()
                .max((a, b) -> Long.compare(latencyTrusted(a) ? a.p95Millis() : 0, latencyTrusted(b) ? b.p95Millis() : 0))
                .orElseThrow();
        return "최대 p95 " + (latencyTrusted(worst) ? worst.p95Millis() + "ms" : "-")
                + " (" + loads.size() + "대)";
    }

    private static int clamp(int rate) {
        return Math.max(Policy.ADMISSION_RATE_MIN, Math.min(Policy.ADMISSION_RATE_MAX, rate));
    }
}
