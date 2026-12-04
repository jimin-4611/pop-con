package com.popcon.systemstatus.dto;

import java.util.List;

/**
 * [A] 관리자 서버 제어: 이 PC의 Docker Compose로 뜬 컨테이너 목록.
 * available=false면 이 서버가 Docker에 붙어 있지 않다 (compose.scale.yaml 없이 띄운 경우).
 */
public record ManagedServers(boolean available, String reason, List<Server> servers) {
    /**
     * service: Compose 서비스 이름 (spring, payment, redis ...). running: 지금 떠 있는지.
     * controllable: 콘솔에서 켜고 끌 수 있는 서비스인지. self: 이 응답을 만든 서버인지
     */
    public record Server(String id, String name, String service, boolean running, String statusText,
                         boolean controllable, boolean self) {}

    public static ManagedServers unavailable(String reason) {
        return new ManagedServers(false, reason, List.of());
    }
}
