package com.popcon.upload.controller;

import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.repository.ImageStorage;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/**
 * [공통] 올린 이미지를 누구나 볼 수 있게 내려준다. 정해진 주소 모양(UploadedImage)이 아니면 파일을 찾지도 않고 404.
 * 파일 이름은 한 번 정하면 내용이 바뀌지 않아 오래 캐시한다.
 */
@RestController
public class UploadedImageController {
    private static final CacheControl IMMUTABLE = CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

    private final ImageStorage storage;

    public UploadedImageController(ImageStorage storage) {
        this.storage = storage;
    }

    @GetMapping("/uploads/images/{year}/{month}/{file}")
    public ResponseEntity<Resource> image(@PathVariable String year, @PathVariable String month,
                                          @PathVariable String file) {
        return UploadedImage.parseUrl(UploadedImage.URL_PREFIX + year + "/" + month + "/" + file)
                .flatMap(image -> storage.load(image).map(resource -> ResponseEntity.ok()
                        .contentType(MediaType.parseMediaType(image.type().mimeType()))
                        .cacheControl(IMMUTABLE)
                        .header("X-Content-Type-Options", "nosniff")
                        .body(resource)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
