package com.popcon.ticketing.domain;

/**
 * [T-18] 서버 한 대가 보고한 최근 부하.
 *
 * @param requests  최근 구간의 예매 API 요청 수
 * @param p95Millis 그 요청들의 응답 시간 p95 (요청이 적으면 믿지 않는다)
 * @param inFlight  보고 순간 처리 중인 예매 API 요청 수
 * @param dbWaiting DB 커넥션을 기다리는 스레드 수
 * @param cpu       CPU 사용률 0~1 (측정할 수 없으면 -1)
 */
public record ServerLoad(String instanceId, long requests, long p95Millis, int inFlight,
                         int dbActive, int dbMax, int dbWaiting, double cpu, long reportedAt) {}
