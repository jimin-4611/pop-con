package com.popcon.ticketing.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.service.TicketingRegistrationService;
import com.popcon.ticketing.service.TicketingRegistrationService.RegistrationResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/partner/ticketing")
public class TicketingRegistrationController {
    private final TicketingRegistrationService service;

    public TicketingRegistrationController(TicketingRegistrationService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationResult register(@AuthenticationPrincipal LoginMember member,
                                       @Valid @RequestBody TicketingRegistrationRequest request) {
        if (member == null) {
            throw new TicketingRegistrationService.OrganizerRequired();
        }
        return service.register(member.getMemberId(), request);
    }

    @ExceptionHandler(TicketingRegistrationService.OrganizerRequired.class)
    public ResponseEntity<Map<String, String>> organizerRequired() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("message", "승인된 행사 주최사만 티켓팅을 등록할 수 있어요."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalidRegistration(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalidRequest() {
        return ResponseEntity.badRequest()
                .body(Map.of("message", "행사 정보, 예매 기간, 좌석 배치 및 가격을 확인해 주세요."));
    }
}
