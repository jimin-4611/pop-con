package com.popcon.ticketing.controller;

import com.popcon.ticketing.dto.AdmissionStatus;
import com.popcon.ticketing.service.AdmissionRateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** [T-18] 관리자: 지금 대기실 입장 속도와 서버별 부하 (권한은 SecurityConfig의 /api/admin/**) */
@RestController
public class AdmissionStatusController {
    private final AdmissionRateService service;

    public AdmissionStatusController(AdmissionRateService service) {
        this.service = service;
    }

    @GetMapping("/api/admin/waiting-room/admission")
    public AdmissionStatus admission() {
        return service.status();
    }
}
