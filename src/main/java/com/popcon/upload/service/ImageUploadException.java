package com.popcon.upload.service;

import com.popcon.common.constant.Policy;
import org.springframework.http.HttpStatus;

/** [공통] 이미지를 올릴 수 없는 이유. 컨트롤러가 {message, code}와 상태 코드로 그대로 응답한다 */
public class ImageUploadException extends RuntimeException {

    public enum Reason {
        FORBIDDEN(HttpStatus.FORBIDDEN, "관계자 계정만 이미지를 올릴 수 있어요."),
        INVALID_IMAGE(HttpStatus.BAD_REQUEST, "JPG, PNG, WEBP 이미지 파일만 올릴 수 있어요."),
        /** 요청에 image 파트가 없음 (다른 이름으로 보냈거나 파일을 고르지 않음) */
        MISSING_IMAGE(HttpStatus.BAD_REQUEST, "올릴 이미지 파일이 없어요. 이미지를 골라 주세요."),
        TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE,
                "이미지는 " + Policy.UPLOAD_IMAGE_MAX_BYTES / (1024 * 1024) + "MB까지 올릴 수 있어요."),
        RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS,
                "이미지는 한 시간에 " + Policy.UPLOAD_IMAGES_PER_HOUR + "장까지 올릴 수 있어요. 잠시 후 다시 시도해 주세요."),
        STORAGE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "이미지를 저장하지 못했어요. 잠시 후 다시 시도해 주세요.");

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

    public ImageUploadException(Reason reason) {
        super(reason.message());
        this.reason = reason;
    }

    public ImageUploadException(Reason reason, Throwable cause) {
        super(reason.message(), cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
