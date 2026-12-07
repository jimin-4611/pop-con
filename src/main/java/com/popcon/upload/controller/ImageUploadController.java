package com.popcon.upload.controller;

import com.popcon.member.security.LoginMember;
import com.popcon.upload.dto.ImageUploadResponse;
import com.popcon.upload.service.ImageUploadException;
import com.popcon.upload.service.ImageUploadException.Reason;
import com.popcon.upload.service.ImageUploadService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.net.URI;
import java.util.Map;

/** [공통] 이미지 업로드: 등록 폼의 이미지 주소 칸 대신 파일을 올리고 저장된 주소를 받는다 */
@RestController
public class ImageUploadController {
    private final ImageUploadService service;

    public ImageUploadController(ImageUploadService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/uploads/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImageUploadResponse> upload(@AuthenticationPrincipal LoginMember member,
                                                      @RequestPart("image") MultipartFile image) {
        ImageUploadResponse uploaded = service.upload(member, image);
        return ResponseEntity.created(URI.create(uploaded.url())).body(uploaded);
    }

    @ExceptionHandler(ImageUploadException.class)
    public ResponseEntity<Map<String, String>> rejected(ImageUploadException error) {
        return reply(error.reason());
    }

    /** application.yaml의 multipart.resolve-lazily 덕분에 이 컨트롤러 안에서 잡힌다 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> tooLarge() {
        return reply(Reason.TOO_LARGE);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Map<String, String>> missingImage() {
        return reply(Reason.MISSING_IMAGE);
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Map<String, String>> badUpload() {
        return reply(Reason.INVALID_IMAGE);
    }

    private static ResponseEntity<Map<String, String>> reply(Reason reason) {
        return ResponseEntity.status(reason.status()).body(Map.of("message", reason.message(), "code", reason.name()));
    }
}
