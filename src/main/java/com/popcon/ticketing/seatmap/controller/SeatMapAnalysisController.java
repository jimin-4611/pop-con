package com.popcon.ticketing.seatmap.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.seatmap.dto.SeatMapAiStatus;
import com.popcon.ticketing.seatmap.dto.SeatMapAnalysisResponse;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.Map;

/** [T-02] 관계자 좌석 배치도 편집기의 AI 사진 분석 */
@RestController
@RequestMapping("/api/partner/seat-map")
public class SeatMapAnalysisController {
    private final SeatMapAnalysisService service;

    public SeatMapAnalysisController(SeatMapAnalysisService service) {
        this.service = service;
    }

    @GetMapping("/ai-status")
    public SeatMapAiStatus aiStatus() {
        return new SeatMapAiStatus(service.isEnabled());
    }

    @PostMapping(path = "/analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SeatMapAnalysisResponse analyze(@AuthenticationPrincipal LoginMember member,
                                           @RequestPart("image") MultipartFile image) {
        return service.analyze(member == null ? null : member.getMemberId(), image);
    }

    @ExceptionHandler(SeatMapAnalysisException.class)
    public ResponseEntity<Map<String, String>> rejected(SeatMapAnalysisException error) {
        return reply(error.reason());
    }

    /** application.yaml의 multipart.resolve-lazily 덕분에 이 컨트롤러 안에서 잡힌다 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> tooLarge() {
        return reply(Reason.TOO_LARGE);
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    public ResponseEntity<Map<String, String>> badUpload() {
        return reply(Reason.INVALID_IMAGE);
    }

    private static ResponseEntity<Map<String, String>> reply(Reason reason) {
        return ResponseEntity.status(reason.status()).body(Map.of("message", reason.message()));
    }
}
