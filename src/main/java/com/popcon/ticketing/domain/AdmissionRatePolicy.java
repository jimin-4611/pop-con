package com.popcon.ticketing.domain;

import com.popcon.common.constant.Policy;

import java.util.List;

/**
 * [T-18] 대기실 입장 속도를 서버 부하로 정한다 (AIMD).
 * 모든 서버가 여유롭고 줄 선 사람이 있으면 조금씩 올리고, 한 대라도 과부하면 바로 절반으로 줄인다.
 * 좌석 조회·선점은 입장한 뒤 몇 초 뒤에 몰리므로, 올릴 때는 천천히 내릴 때는 크게 바꾼다.
 */
public final class AdmissionRatePolicy {
    public enum Verdict { OVERLOADED, BUSY, HEALTHY, NO_REPORT, FIXED }

    public record Decision(int rate, Verdict verdict, String reason) {}

    private AdmissionRatePolicy() {}

    public static Decision next(int currentRate, List<ServerLoad> loads, boolean demand, long idleMillis) {
        int rate = clamp(currentRate);
        if (loads.isEmpty()) return new Decision(rate, Verdict.NO_REPORT, "부하 보고 없음");

        String overload = overloadReason(loads);
        if (overload != null) {
            int lowered = clamp((int) Math.floor(rate * Policy.ADMISSION_RATE_DECREASE));
            return new Decision(lowered, Verdict.OVERLOADED, overload);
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

    private static String overloadReason(List<ServerLoad> loads) {
        for (ServerLoad load : loads) {
            if (latencyTrusted(load) && load.p95Millis() >= Policy.SERVER_LOAD_OVERLOAD_P95_MILLIS) {
                return load.instanceId() + " p95 " + load.p95Millis() + "ms";
            }
            if (load.dbWaiting() >= Policy.SERVER_LOAD_OVERLOAD_DB_WAITING) {
                return load.instanceId() + " DB 커넥션 대기 " + load.dbWaiting();
            }
            if (load.cpu() >= Policy.SERVER_LOAD_OVERLOAD_CPU) {
                return load.instanceId() + " CPU " + Math.round(load.cpu() * 100) + "%";
            }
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
