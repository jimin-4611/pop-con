package com.popcon.upload.service;

import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.mapper.UploadedImageMapper;
import com.popcon.upload.repository.LocalDiskImageStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * [공통] 서버가 뜰 때, 예전에 서버 디스크에 저장한 업로드 이미지 중 DB(uploaded_image)에 없는 것을 옮겨 넣는다.
 * 주소가 같으므로 행사·상품에 저장된 이미지 주소는 바꾸지 않는다. 디스크 파일은 지우지 않는다.
 * 여러 번 돌아도 같은 file_key는 한 번만 들어간다 (INSERT IGNORE). 실패해도 서버 시작은 막지 않는다.
 */
@Component
public class DiskImageImporter {
    private static final Logger log = LoggerFactory.getLogger(DiskImageImporter.class);

    private final LocalDiskImageStorage disk;
    private final UploadedImageMapper mapper;

    public DiskImageImporter(LocalDiskImageStorage disk, UploadedImageMapper mapper) {
        this.disk = disk;
        this.mapper = mapper;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void importOnStartup() {
        try {
            int imported = importAll();
            if (imported > 0) {
                log.info("[공통] 디스크에 있던 업로드 이미지 {}개를 DB로 옮겼습니다", imported);
            }
        } catch (RuntimeException | IOException e) {
            log.warn("[공통] 디스크 업로드 이미지를 DB로 옮기지 못했습니다 (uploaded_image 테이블이 있는지 확인): {}", e.getMessage());
        }
    }

    int importAll() throws IOException {
        int imported = 0;
        for (UploadedImage image : disk.list()) {
            String key = image.relativePath();
            if (mapper.existsByFileKey(key)) {
                continue;
            }
            Optional<byte[]> bytes = read(image);
            // 확장자와 실제 내용이 다른 파일은 옮기지 않는다 (업로드 때와 같은 기준)
            if (bytes.isEmpty() || ImageType.sniff(bytes.get()).filter(image.type()::equals).isEmpty()) {
                log.warn("[공통] 형식이 맞지 않아 옮기지 않은 이미지: {}", key);
                continue;
            }
            imported += mapper.insert(key, image.type().mimeType(), bytes.get(), null);
        }
        return imported;
    }

    private Optional<byte[]> read(UploadedImage image) throws IOException {
        Optional<Resource> resource = disk.load(image);
        if (resource.isEmpty()) {
            return Optional.empty();
        }
        try (InputStream in = resource.get().getInputStream()) {
            return Optional.of(in.readAllBytes());
        }
    }
}
