package com.popcon.ticketing.seatmap.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.ticketing.seatmap.dto.SeatMapSectionCountResponse;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException;
import com.popcon.ticketing.seatmap.service.SeatMapAnalysisException.Reason;
import com.popcon.ticketing.seatmap.service.SeatMapSectionCountService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.util.Map;

/** [T-02] AI 사진 분석의 두 번째 단계: 구역 하나를 확대한 사진에서 열마다 좌석 수를 다시 센다 */
@RestController
@RequestMapping("/api/partner/seat-map")
public class SeatMapSectionCountController {
    private final SeatMapSectionCountService service;

    public SeatMapSectionCountController(SeatMapSectionCountService service) {
        this.service = service;
    }

    @PostMapping(path = "/analyze-section", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SeatMapSectionCountResponse count(@AuthenticationPrincipal LoginMember member,
                                             @RequestPart("image") MultipartFile image,
                                             @RequestParam(name = "rows", defaultValue = "0") int rows) {
        return service.count(member == null ? null : member.getMemberId(), image, rows);
    }

    @ExceptionHandler(SeatMapAnalysisException.class)
    public ResponseEntity<Map<String, String>> rejected(SeatMapAnalysisException error) {
        return reply(error.reason());
    }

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
