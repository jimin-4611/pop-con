package com.popcon.ticketing.domain;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Decision;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-18] 입장 속도: 여유로우면 조금씩 올리고, 서버 절반 이상이 과부하면 절반으로, 줄이 없으면 유지 후 시작값으로 */
class AdmissionRatePolicyTest {

    private static ServerLoad load(String id, long requests, long p95, int dbWaiting, double cpu) {
        return new ServerLoad(id, requests, p95, 0, 3, 10, dbWaiting, cpu, 0);
    }

    private static ServerLoad healthy(String id) {
        return load(id, 200, 100, 0, 0.2);
    }

    private static ServerLoad slow(String id) {
        return load(id, 200, Policy.SERVER_LOAD_OVERLOAD_P95_MILLIS, 0, 0.2);
    }

    /** 마지막으로 낮춘 지 충분히 지난 상태에서의 판정 */
    private static Decision next(int rate, List<ServerLoad> loads, boolean demand, long idleMillis) {
        return AdmissionRatePolicy.next(rate, loads, demand, idleMillis, Policy.ADMISSION_DECREASE_COOLDOWN_MILLIS);
    }

    @Test
    void healthyServersWithQueuedUsersRaiseTheRateByOneStep() {
        Decision d = next(10, List.of(healthy("a"), healthy("b")), true, 0);

        assertThat(d.rate()).isEqualTo(10 + Policy.ADMISSION_RATE_STEP);
        assertThat(d.verdict()).isEqualTo(Verdict.HEALTHY);
    }

    @Test
    void halfOrMoreSlowServersHalveTheRate() {
        Decision d = next(40, List.of(healthy("a"), slow("b"), slow("c")), true, 0);

        assertThat(d.rate()).isEqualTo(20);
        assertThat(d.verdict()).isEqualTo(Verdict.OVERLOADED);
        assertThat(d.reason()).contains("b").contains("p95");
        assertThat(next(40, List.of(healthy("a"), slow("b")), true, 0).rate()).isEqualTo(20);
        assertThat(next(40, List.of(slow("a")), true, 0).rate()).isEqualTo(20);
    }

    @Test
    void oneSlowServerOutOfThreeKeepsTheRateWithoutRaisingIt() {
        Decision d = next(40, List.of(healthy("a"), slow("b"), healthy("c")), true, 0);

        assertThat(d.rate()).isEqualTo(40);
        assertThat(d.verdict()).isEqualTo(Verdict.BUSY);
        assertThat(d.reason()).contains("b");
    }

    @Test
    void rateIsNotLoweredAgainRightAfterADecrease() {
        List<ServerLoad> loads = List.of(slow("a"));

        Decision soon = AdmissionRatePolicy.next(20, loads, true, 0, Policy.ADMISSION_DECREASE_COOLDOWN_MILLIS - 1);
        Decision later = AdmissionRatePolicy.next(20, loads, true, 0, Policy.ADMISSION_DECREASE_COOLDOWN_MILLIS);

        assertThat(soon.rate()).isEqualTo(20);
        assertThat(soon.verdict()).isEqualTo(Verdict.OVERLOADED);
        assertThat(later.rate()).isEqualTo(10);
    }

    @Test
    void withoutQueuedUsersOverloadDoesNotLowerTheRateBelowStart() {
        assertThat(next(6, List.of(slow("a")), false, 0).rate()).isEqualTo(Policy.ADMISSION_RATE_START);
        assertThat(next(6, List.of(slow("a")), true, 0).rate()).isEqualTo(3);
        assertThat(next(2, List.of(slow("a")), false, 0).rate()).isEqualTo(2);
    }

    @Test
    void waitingForDbConnectionsOrHighCpuIsOverload() {
        assertThat(next(40, List.of(load("a", 200, 100, Policy.SERVER_LOAD_OVERLOAD_DB_WAITING, 0.2)),
                true, 0).verdict()).isEqualTo(Verdict.OVERLOADED);
        assertThat(next(40, List.of(load("a", 200, 100, 0, 0.95)),
                true, 0).verdict()).isEqualTo(Verdict.OVERLOADED);
    }

    @Test
    void latencyFromTooFewRequestsIsNotTrusted() {
        Decision d = next(10, List.of(load("a", Policy.SERVER_LOAD_MIN_REQUESTS - 1, 5_000, 0, 0.2)), true, 0);

        assertThat(d.verdict()).isEqualTo(Verdict.HEALTHY);
        assertThat(d.rate()).isGreaterThan(10);
    }

    @Test
    void betweenHealthyAndOverloadedTheRateStays() {
        Decision d = next(20, List.of(load("a", 200, 600, 0, 0.2)), true, 0);

        assertThat(d.rate()).isEqualTo(20);
        assertThat(d.verdict()).isEqualTo(Verdict.BUSY);
    }

    @Test
    void rateNeverLeavesTheConfiguredRange() {
        assertThat(next(Policy.ADMISSION_RATE_MAX, List.of(healthy("a")), true, 0).rate())
                .isEqualTo(Policy.ADMISSION_RATE_MAX);
        assertThat(next(Policy.ADMISSION_RATE_MIN,
                List.of(load("a", 200, 5_000, 0, 0.2)), true, 0).rate()).isEqualTo(Policy.ADMISSION_RATE_MIN);
    }

    @Test
    void withoutQueuedUsersTheRateIsKeptThenResetToStartForTheNextRush() {
        assertThat(next(50, List.of(healthy("a")), false, 1_000).rate()).isEqualTo(50);
        assertThat(next(50, List.of(healthy("a")), false,
                Policy.ADMISSION_IDLE_RESET_SECONDS * 1_000L).rate()).isEqualTo(Policy.ADMISSION_RATE_START);
    }

    @Test
    void noReportsKeepTheRate() {
        Decision d = next(12, List.of(), true, 0);

        assertThat(d.rate()).isEqualTo(12);
        assertThat(d.verdict()).isEqualTo(Verdict.NO_REPORT);
    }

    @Test
    void paceSplitsTheRateAcrossRoomsWithoutExceedingIt() {
        assertThat(AdmissionRatePolicy.pace(60, 1)).isEqualTo(new AdmissionRatePolicy.Pace(60, 1_000));
        // 60명을 7개 회차에: 회차당 8명 (합 56명, 60명을 넘지 않는다)
        assertThat(AdmissionRatePolicy.pace(60, 7)).isEqualTo(new AdmissionRatePolicy.Pace(8, 1_000));
    }

    @Test
    void moreRoomsThanTheRateStretchTheIntervalInsteadOfAdmittingOneEach() {
        // 초당 4명을 10개 회차에: 회차마다 3초에 1명 (합 초당 약 3.3명, 예전에는 초당 10명)
        assertThat(AdmissionRatePolicy.pace(4, 10)).isEqualTo(new AdmissionRatePolicy.Pace(1, 3_000));
        assertThat(AdmissionRatePolicy.pace(1, 2)).isEqualTo(new AdmissionRatePolicy.Pace(1, 2_000));
        assertThat(AdmissionRatePolicy.pace(5, 0)).isEqualTo(new AdmissionRatePolicy.Pace(5, 1_000));
    }
}
