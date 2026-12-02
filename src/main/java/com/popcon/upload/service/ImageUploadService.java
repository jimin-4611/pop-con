package com.popcon.upload.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.security.LoginMember;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.dto.ImageUploadResponse;
import com.popcon.upload.repository.ImageStorage;
import com.popcon.upload.repository.ImageUploadRateRepository;
import com.popcon.upload.service.ImageUploadException.Reason;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Set;

/**
 * [공통] 관계자·관리자가 포스터·대표 이미지·로고·상품·숙소 사진 파일을 올린다. 돌려준 주소를 각 등록 폼이 그대로 저장한다.
 * 파일 이름·Content-Type은 믿지 않고 내용(매직 바이트)으로 형식을 정하며, 저장 이름은 서버가 만든다.
 * TODO(확인 필요): 사진 속 위치(EXIF GPS) 등 메타데이터 제거, 크기 줄이기, 어느 폼에도 쓰이지 않은 파일 정리는 아직 하지 않는다.
 */
@Service
public class ImageUploadService {
    private static final Logger log = LoggerFactory.getLogger(ImageUploadService.class);
    private static final Set<String> UPLOADER_ROLES = Set.of("ROLE_PARTNER", "ROLE_ADMIN");

    private final ImageStorage storage;
    private final ImageUploadRateRepository rate;

    public ImageUploadService(ImageStorage storage, ImageUploadRateRepository rate) {
        this.storage = storage;
        this.rate = rate;
    }

    public ImageUploadResponse upload(LoginMember member, MultipartFile image) {
        if (member == null || member.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).noneMatch(UPLOADER_ROLES::contains)) {
            throw new ImageUploadException(Reason.FORBIDDEN);
        }
        if (image == null || image.isEmpty()) {
            throw new ImageUploadException(Reason.INVALID_IMAGE);
        }
        if (image.getSize() > Policy.UPLOAD_IMAGE_MAX_BYTES) {
            throw new ImageUploadException(Reason.TOO_LARGE);
        }
        byte[] bytes = read(image);
        ImageType type = ImageType.sniff(bytes).orElseThrow(() -> new ImageUploadException(Reason.INVALID_IMAGE));
        if (!rate.tryAcquire(member.getMemberId(), System.currentTimeMillis())) {
            throw new ImageUploadException(Reason.RATE_LIMITED);
        }
        try {
            UploadedImage stored = storage.store(bytes, type, member.getMemberId());
            return new ImageUploadResponse(stored.url());
        } catch (IOException e) {
            log.error("[공통] 이미지 업로드 저장 실패", e);
            throw new ImageUploadException(Reason.STORAGE_FAILED, e);
        }
    }

    private static byte[] read(MultipartFile image) {
        try {
            return image.getBytes();
        } catch (IOException e) {
            throw new ImageUploadException(Reason.INVALID_IMAGE);
        }
    }
}
