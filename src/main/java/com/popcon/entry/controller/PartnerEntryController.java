package com.popcon.entry.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.entry.dto.EntryRegistrationRequest;
import com.popcon.entry.dto.EntryRows.PartnerEventRow;
import com.popcon.entry.service.EntryException;
import com.popcon.entry.service.EntryRegistrationService;
import com.popcon.entry.service.PartnerEventService;
import com.popcon.member.security.LoginMember;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * [P] 관계자 API: 일반예매(입장권) 행사 등록, 내 행사 목록. /api/partner/** 는 ROLE_PARTNER (SecurityConfig),
 * 승인된 주최사인지·소유자인지는 서비스에서 DB로 확인한다.
 */
@RestController
@RequestMapping("/api/partner")
public class PartnerEntryController {

    private final EntryRegistrationService registrationService;
    private final PartnerEventService partnerEventService;

    public PartnerEntryController(EntryRegistrationService registrationService,
                                  PartnerEventService partnerEventService) {
        this.registrationService = registrationService;
        this.partnerEventService = partnerEventService;
    }

    @PostMapping("/entry-events")
    @ResponseStatus(HttpStatus.CREATED)
    public EntryRegistrationService.Result register(@AuthenticationPrincipal LoginMember member,
                                                    @Valid @RequestBody EntryRegistrationRequest request) {
        return registrationService.register(requireLogin(member), request);
    }

    @GetMapping("/events")
    public PageResponse<PartnerEventRow> myEvents(@AuthenticationPrincipal LoginMember member, PageRequest page) {
        return partnerEventService.myEvents(requireLogin(member), page);
    }

    @ExceptionHandler(EntryException.class)
    public ResponseEntity<Map<String, String>> handle(EntryException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("message", error.getMessage()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Map<String, String>> invalid() {
        return ResponseEntity.badRequest()
                .body(Map.of("message", "행사 정보, 예약 접수 기간, 방문 시간대와 정원을 확인해 주세요."));
    }

    private static long requireLogin(LoginMember member) {
        if (member == null) {
            throw new EntryException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        return member.getMemberId();
    }
}
