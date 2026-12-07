package com.popcon.ticketing.controller;

import com.popcon.common.constant.Policy;
import com.popcon.entry.service.PartnerEventService;
import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.dto.TicketingEditDtos.EditView;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateResult;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.service.TicketingRegistrationService;
import com.popcon.ticketing.service.TicketingRegistrationService.EditRejected;
import com.popcon.ticketing.service.TicketingRegistrationService.RegistrationResult;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.text.NumberFormat;
import java.util.Locale;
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

    /** [P-03] 등록한 티켓팅 수정 화면 */
    @GetMapping("/{ticketingId}")
    public EditView detail(@AuthenticationPrincipal LoginMember member, @PathVariable long ticketingId) {
        if (member == null) {
            throw new TicketingRegistrationService.OrganizerRequired();
        }
        return service.detail(member.getMemberId(), ticketingId);
    }

    /** [P-03] 수정 저장. 저장하면 다시 심사 대기(PENDING)가 된다 */
    @PutMapping("/{ticketingId}")
    public UpdateResult update(@AuthenticationPrincipal LoginMember member, @PathVariable long ticketingId,
                               @Valid @RequestBody UpdateRequest request) {
        if (member == null) {
            throw new TicketingRegistrationService.OrganizerRequired();
        }
        return service.update(member.getMemberId(), ticketingId, request);
    }

    @ExceptionHandler(EditRejected.class)
    public ResponseEntity<Map<String, String>> editRejected(EditRejected error) {
        return ResponseEntity.status(error.rejection().status)
                .body(Map.of("message", error.getMessage(), "code", error.rejection().name()));
    }

    @ExceptionHandler(TicketingRegistrationService.OrganizerRequired.class)
    public ResponseEntity<Map<String, String>> organizerRequired(TicketingRegistrationService.OrganizerRequired error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("message", error.suspended() ? PartnerEventService.SUSPENDED_MESSAGE
                        : "승인된 행사 주최사만 티켓팅을 등록할 수 있어요."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalidRegistration(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
    }

    /**
     * [BBE-8] 주소의 ID가 숫자가 아니면(/abc, long 범위 초과) 고정 문구로 돌려준다.
     * 이 처리기가 없으면 원인 NumberFormatException이 위의 IllegalArgumentException 처리기로 가서
     * "For input string" 같은 내부 문구가 그대로 나갔다. 문구는 공통 ApiErrorAttributes와 같은 모양이다
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, String>> typeMismatch(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.badRequest().body(Map.of("message", "'" + error.getName() + "' 값의 형식이 올바르지 않아요."));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalidRequest(MethodArgumentNotValidException error) {
        // [P] 좌석 가격 상한을 넘으면 어느 값이 문제인지 알려 준다
        boolean price = error.getBindingResult().getFieldErrors().stream()
                .anyMatch(field -> field.getField().endsWith(".price") && "Max".equals(field.getCode()));
        return ResponseEntity.badRequest().body(Map.of("message", price
                ? "좌석 가격은 " + NumberFormat.getIntegerInstance(Locale.KOREA).format(Policy.REGISTRATION_MAX_PRICE)
                        + "원까지 입력할 수 있어요."
                : INVALID_MESSAGE));
    }

    /** 날짜·카테고리처럼 JSON을 읽지 못한 값도 같은 안내로 돌려준다 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> unreadable() {
        return ResponseEntity.badRequest().body(Map.of("message", INVALID_MESSAGE));
    }

    private static final String INVALID_MESSAGE = "행사 정보, 예매 기간, 좌석 배치 및 가격을 확인해 주세요.";
}
