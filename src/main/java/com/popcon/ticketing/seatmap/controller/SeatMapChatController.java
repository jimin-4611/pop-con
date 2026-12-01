package com.popcon.ticketing.seatmap.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.seatmap.dto.SeatMapChatRequest;
import com.popcon.ticketing.seatmap.dto.SeatMapChatResponse;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.ticketing.seatmap.service.SeatMapChatService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** [T-02] 관계자 좌석 배치도 편집기의 AI 대화 (말로 배치도 만들기·고치기) */
@RestController
@RequestMapping("/api/partner/seat-map")
public class SeatMapChatController {
    private final SeatMapChatService service;

    public SeatMapChatController(SeatMapChatService service) {
        this.service = service;
    }

    @PostMapping(path = "/chat", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SeatMapChatResponse chat(@AuthenticationPrincipal LoginMember member, @RequestBody SeatMapChatRequest request) {
        return service.chat(member == null ? null : member.getMemberId(), request);
    }

    @ExceptionHandler(SeatMapAnalysisException.class)
    public ResponseEntity<Map<String, String>> rejected(SeatMapAnalysisException error) {
        return reply(error.reason());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, String>> badBody() {
        return reply(Reason.CHAT_INVALID);
    }

    private static ResponseEntity<Map<String, String>> reply(Reason reason) {
        return ResponseEntity.status(reason.status()).body(Map.of("message", reason.message()));
    }
}
