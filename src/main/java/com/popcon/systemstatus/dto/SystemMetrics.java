package com.popcon.systemstatus.dto;

import java.util.List;

/** [A] 관리자 그래프: 메인 앱 서버마다 몇 초 간격으로 잰 값의 시간 흐름. stepSeconds: 측정 간격 */
public record SystemMetrics(long now, int stepSeconds, List<Series> servers) {
    public record Series(String id, List<Point> points) {}

    /**
     * 한 구간의 측정값. requestsPerSecond: 받은 요청, avgMillis: 평균 응답 시간 (요청이 없으면 0),
     * errorsPerSecond: 5xx 응답, queriesPerSecond: SQL 실행, cpuPercent: 이 서버 프로세스의 CPU (코어 하나를 다 쓰면 100),
     * heapMb: 쓰고 있는 힙 메모리, dbActive: 쓰고 있는 DB 커넥션 수
     */
    public record Point(long t, double requestsPerSecond, double avgMillis, double errorsPerSecond,
                        double queriesPerSecond, double cpuPercent, long heapMb, int dbActive) {}
}
