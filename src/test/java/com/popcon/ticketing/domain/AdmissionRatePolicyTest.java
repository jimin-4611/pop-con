package com.popcon.ticketing.domain;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Decision;
import com.popcon.ticketing.domain.AdmissionRatePolicy.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-18] 입장 속도: 여유로우면 조금씩 올리고, 한 대라도 과부하면 절반으로, 줄이 없으면 유지 후 시작값으로 */
class AdmissionRatePolicyTest {

    private static ServerLoad load(String id, long requests, long p95, int dbWaiting, double cpu) {
        return new ServerLoad(id, requests, p95, 0, 3, 10, dbWaiting, cpu, 0);
    }

    private static ServerLoad healthy(String id) {
        return load(id, 200, 100, 0, 0.2);
    }

    @Test
    void healthyServersWithQueuedUsersRaiseTheRateByOneStep() {
        Decision d = AdmissionRatePolicy.next(10, List.of(healthy("a"), healthy("b")), true, 0);

        assertThat(d.rate()).isEqualTo(10 + Policy.ADMISSION_RATE_STEP);
        assertThat(d.verdict()).isEqualTo(Verdict.HEALTHY);
    }

    @Test
    void oneSlowServerHalvesTheRate() {
        Decision d = AdmissionRatePolicy.next(40, List.of(healthy("a"),
                load("b", 200, Policy.SERVER_LOAD_OVERLOAD_P95_MILLIS, 0, 0.2)), true, 0);

        assertThat(d.rate()).isEqualTo(20);
        assertThat(d.verdict()).isEqualTo(Verdict.OVERLOADED);
        assertThat(d.reason()).contains("b").contains("p95");
    }

    @Test
    void waitingForDbConnectionsOrHighCpuIsOverload() {
        assertThat(AdmissionRatePolicy.next(40, List.of(load("a", 200, 100, Policy.SERVER_LOAD_OVERLOAD_DB_WAITING, 0.2)),
                true, 0).verdict()).isEqualTo(Verdict.OVERLOADED);
        assertThat(AdmissionRatePolicy.next(40, List.of(load("a", 200, 100, 0, 0.95)),
                true, 0).verdict()).isEqualTo(Verdict.OVERLOADED);
    }

    @Test
    void latencyFromTooFewRequestsIsNotTrusted() {
        Decision d = AdmissionRatePolicy.next(10, List.of(load("a", Policy.SERVER_LOAD_MIN_REQUESTS - 1, 5_000, 0, 0.2)), true, 0);

        assertThat(d.verdict()).isEqualTo(Verdict.HEALTHY);
        assertThat(d.rate()).isGreaterThan(10);
    }

    @Test
    void betweenHealthyAndOverloadedTheRateStays() {
        Decision d = AdmissionRatePolicy.next(20, List.of(load("a", 200, 600, 0, 0.2)), true, 0);

        assertThat(d.rate()).isEqualTo(20);
        assertThat(d.verdict()).isEqualTo(Verdict.BUSY);
    }

    @Test
    void rateNeverLeavesTheConfiguredRange() {
        assertThat(AdmissionRatePolicy.next(Policy.ADMISSION_RATE_MAX, List.of(healthy("a")), true, 0).rate())
                .isEqualTo(Policy.ADMISSION_RATE_MAX);
        assertThat(AdmissionRatePolicy.next(Policy.ADMISSION_RATE_MIN,
                List.of(load("a", 200, 5_000, 0, 0.2)), true, 0).rate()).isEqualTo(Policy.ADMISSION_RATE_MIN);
    }

    @Test
    void withoutQueuedUsersTheRateIsKeptThenResetToStartForTheNextRush() {
        assertThat(AdmissionRatePolicy.next(50, List.of(healthy("a")), false, 1_000).rate()).isEqualTo(50);
        assertThat(AdmissionRatePolicy.next(50, List.of(healthy("a")), false,
                Policy.ADMISSION_IDLE_RESET_SECONDS * 1_000L).rate()).isEqualTo(Policy.ADMISSION_RATE_START);
    }

    @Test
    void noReportsKeepTheRate() {
        Decision d = AdmissionRatePolicy.next(12, List.of(), true, 0);

        assertThat(d.rate()).isEqualTo(12);
        assertThat(d.verdict()).isEqualTo(Verdict.NO_REPORT);
    }
}
