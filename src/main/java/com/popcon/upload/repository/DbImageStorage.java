package com.popcon.upload.repository;

import com.popcon.common.constant.Policy;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.domain.UploadedImageData;
import com.popcon.upload.mapper.UploadedImageMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

/**
 * [공통] 이미지 업로드 파일을 DB(uploaded_image)에 둔다. 같은 DB를 쓰는 서버라면 어느 서버로 들어와도 같은 이미지가 보인다.
 * 공개 주소 모양(/uploads/images/yyyy/MM/uuid.확장자)은 디스크 저장 때와 같아서, 이미 저장된 행사·상품의 이미지 주소는 그대로 쓴다.
 */
@Primary
@Repository
public class DbImageStorage implements ImageStorage {

    private final UploadedImageMapper mapper;
    private final Clock clock;

    @Autowired
    public DbImageStorage(UploadedImageMapper mapper) {
        this(mapper, Clock.system(Policy.ZONE));
    }

    DbImageStorage(UploadedImageMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    public UploadedImage store(byte[] bytes, ImageType type) throws IOException {
        return store(bytes, type, null);
    }

    @Override
    public UploadedImage store(byte[] bytes, ImageType type, Long uploaderId) throws IOException {
        UploadedImage image = new UploadedImage(YearMonth.now(clock), UUID.randomUUID(), type);
        if (mapper.insert(image.relativePath(), type.mimeType(), bytes, uploaderId) != 1) {
            throw new IOException("이미지를 DB에 저장하지 못했습니다: " + image.relativePath());
        }
        return image;
    }

    @Override
    public Optional<Resource> load(UploadedImage image) {
        return Optional.ofNullable(mapper.findDataByFileKey(image.relativePath()))
                .map(UploadedImageData::getData)
                .map(ByteArrayResource::new);
    }
}
