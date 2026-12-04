package com.popcon.systemstatus.controller;

import com.popcon.systemstatus.dto.SystemMetrics;
import com.popcon.systemstatus.dto.SystemStatus;
import com.popcon.systemstatus.service.MetricsRecorder;
import com.popcon.systemstatus.service.SystemStatusService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** [A] 관리자: 서버·외부 연동 상태와 연결별 처리량 (권한은 SecurityConfig의 /api/admin/**) */
@RestController
public class SystemStatusController {
    private final SystemStatusService service;
    private final MetricsRecorder metrics;

    public SystemStatusController(SystemStatusService service, MetricsRecorder metrics) {
        this.service = service;
        this.metrics = metrics;
    }

    /** 그래프용: 서버별 요청·응답 시간·오류·쿼리·CPU·메모리의 최근 기록 (최대 30분) */
    @GetMapping("/api/admin/system-metrics")
    public SystemMetrics metrics(@RequestParam(defaultValue = "15") int minutes) {
        return metrics.recent(minutes);
    }

    @GetMapping("/api/admin/system-status")
    public SystemStatus status() {
        return service.status();
    }
}
