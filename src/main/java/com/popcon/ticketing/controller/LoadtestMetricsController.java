package com.popcon.ticketing.controller;

import com.popcon.ticketing.domain.ServerLoad;
import com.popcon.ticketing.service.AdmissionRateService;
import com.popcon.ticketing.service.ServerLoadMonitor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("loadtest")
public class LoadtestMetricsController {
    private final AdmissionRateService admission;
    private final ServerLoadMonitor monitor;
    private final String labels;

    public LoadtestMetricsController(AdmissionRateService admission, ServerLoadMonitor monitor,
                                     @Value("${popcon.loadtest.run-id:manual}") String runId) {
        this.admission = admission;
        this.monitor = monitor;
        this.labels = "{testid=\"" + runId.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"}";
    }

    @GetMapping(value = "/internal/loadtest/metrics", produces = "text/plain;version=0.0.4;charset=UTF-8")
    public String metrics() {
        ServerLoad sample = monitor.sample(System.currentTimeMillis());
        StringBuilder body = new StringBuilder();
        gauge(body, "popcon_admission_configured_per_second", admission.effectiveRate());
        gauge(body, "popcon_booking_db_connections_pending", sample.dbWaiting());
        gauge(body, "popcon_booking_db_connections_active", sample.dbActive());
        gauge(body, "popcon_booking_api_window_requests", sample.requests());
        gauge(body, "popcon_booking_api_window_p95_seconds", sample.p95Millis() / 1_000.0);
        return body.toString();
    }

    private void gauge(StringBuilder body, String name, Number value) {
        body.append("# TYPE ").append(name).append(" gauge\n")
                .append(name).append(labels).append(' ').append(value).append('\n');
    }
}
