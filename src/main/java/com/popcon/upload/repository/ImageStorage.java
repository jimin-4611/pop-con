package com.popcon.upload.repository;

import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import org.springframework.core.io.Resource;

import java.io.IOException;
import java.util.Optional;

/**
 * [공통] 이미지 업로드 파일 저장소. 지금은 서버 디스크(LocalDiskImageStorage)이고,
 * 서버를 여러 대로 늘리거나 운영에 올릴 때 S3 같은 객체 저장소 구현으로 바꾼다.
 */
public interface ImageStorage {

    /** 이미 형식 검사를 마친 사진을 새 이름으로 저장한다 */
    UploadedImage store(byte[] bytes, ImageType type) throws IOException;

    Optional<Resource> load(UploadedImage image);
}
