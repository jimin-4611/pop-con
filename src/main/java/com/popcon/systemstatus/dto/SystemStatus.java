package com.popcon.systemstatus.dto;

import java.util.List;

/**
 * [A] 관리자용 시스템 상태. 메인 앱이 직접 확인한 값만 담는다.
 *
 * @param checkedAt 서버가 확인한 시각 (epoch ms, 서버 시각)
 * @param nodes     구성 요소별 상태
 * @param links     연결별 최근 1분 처리량
 * @param instances 메인 앱 서버 목록 (여러 대를 띄우면 대수만큼)
 */
public record SystemStatus(long checkedAt, List<Node> nodes, List<Link> links, List<Instance> instances) {

    /** UP 정상 / SLOW 지연 / DOWN 응답 없음 / OFF 이 서버에서 쓰지 않거나 설정이 비어 있음 */
    public enum State { UP, SLOW, DOWN, OFF }

    /**
     * @param id        화면의 노드 ID (spring, payment, redis, es, mysql, rabbitmq, social, ai, smtp, toss, mockpg)
     * @param latencyMs 확인에 걸린 시간. DOWN·OFF면 null
     * @param detail    무엇을 어떻게 확인했는지, 밀린 건수 등
     */
    public record Node(String id, State state, Long latencyMs, String detail) {}

    /**
     * @param id        화면의 연결 ID (b-s, s-db ...)
     * @param perMinute 최근 1분 동안 이 연결로 지나간 건수. 잴 수 없는 연결은 null
     * @param unit      perMinute의 단위 (요청, 쿼리 ...)
     */
    public record Link(String id, Long perMinute, String unit) {}

    /**
     * 메인 앱 서버 한 대.
     *
     * @param state             UP 보고 중 / DOWN 보고가 끊김
     * @param requestsPerMinute 이 서버가 최근 1분에 받은 요청 수
     * @param queriesPerMinute  이 서버가 최근 1분에 보낸 쿼리 수 (MyBatis)
     * @param reportedAt        마지막 보고 시각 (epoch ms)
     * @param self              이 응답을 만든 서버인지
     */
    public record Instance(String id, State state, long requestsPerMinute, long queriesPerMinute, long reportedAt,
                           boolean self) {}
}
