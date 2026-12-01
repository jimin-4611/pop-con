package com.popcon.ticketing.seatmap.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.seatmap.repository.SeatMapAiRateRepository;
import org.springframework.http.HttpStatus;

/** [T-02] AI 사진 분석을 할 수 없는 이유. 컨트롤러가 status와 message를 그대로 응답한다 */
public class SeatMapAnalysisException extends RuntimeException {

    public enum Reason {
        NOT_ORGANIZER(HttpStatus.FORBIDDEN, "승인된 행사 주최사만 사진 분석을 쓸 수 있어요."),
        DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "사진 분석을 쓸 수 없어요. 관리자에게 AI 설정을 확인해 달라고 해 주세요."),
        INVALID_IMAGE(HttpStatus.BAD_REQUEST, "JPG, PNG, WEBP 사진 파일만 올릴 수 있어요."),
        TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE,
                "사진은 " + Policy.SEAT_MAP_AI_MAX_IMAGE_BYTES / (1024 * 1024) + "MB까지 올릴 수 있어요."),
        RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
                "사진 분석은 한 시간에 " + Policy.SEAT_MAP_AI_PER_HOUR + "번까지 할 수 있어요. 잠시 후 다시 시도해 주세요."),
        AI_FAILED(HttpStatus.BAD_GATEWAY, "사진을 읽지 못했어요. 잠시 후 다시 시도해 주세요."),
        CHAT_INVALID(HttpStatus.BAD_REQUEST, "보낼 말을 적어 주세요."),
        CHAT_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
                "AI 대화는 한 시간에 " + SeatMapAiRateRepository.CHAT_PER_HOUR + "번까지 할 수 있어요. 잠시 후 다시 시도해 주세요."),
        CHAT_FAILED(HttpStatus.BAD_GATEWAY, "AI가 답하지 못했어요. 잠시 후 다시 시도해 주세요.");

        private final HttpStatus status;
        private final String message;

        Reason(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }

        public HttpStatus status() {
            return status;
        }

        public String message() {
            return message;
        }
    }

    private final Reason reason;

    public SeatMapAnalysisException(Reason reason) {
        super(reason.message());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
