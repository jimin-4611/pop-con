package com.popcon.upload.repository;

import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.util.Optional;

/**
 * [공통] 이미지 업로드 파일 저장소. 지금은 DB(DbImageStorage)이고, 예전 서버 디스크 저장(LocalDiskImageStorage)은
 * 디스크에 남은 이미지를 DB로 옮길 때만 쓴다. 운영에 올릴 때 S3 같은 객체 저장소 구현으로 바꿀 수 있다.
 */
public interface ImageStorage {

    /** 이미 형식 검사를 마친 사진을 새 이름으로 저장한다 */
    UploadedImage store(byte[] bytes, ImageType type) throws IOException;

    /** 올린 회원을 함께 남길 수 있는 저장소는 이 메서드를 다시 구현한다 */
    default UploadedImage store(byte[] bytes, ImageType type, Long uploaderId) throws IOException {
        return store(bytes, type);
    }

    Optional<Resource> load(UploadedImage image);
}
