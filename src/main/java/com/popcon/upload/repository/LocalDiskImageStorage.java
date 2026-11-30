package com.popcon.upload.repository;

import com.popcon.common.constant.Policy;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

/**
 * [공통] 이미지 업로드 파일을 popcon.upload.dir/images/yyyy/MM/uuid.확장자 로 둔다.
 * 같은 폴더의 임시 파일에 다 쓴 뒤 한 번에 옮겨서, 읽는 쪽이 반쯤 쓰인 파일을 보지 않게 한다.
 * TODO(확인 필요): 서버 여러 대·운영 환경은 공유 볼륨 대신 객체 저장소(S3 등)로 옮긴다.
 */
@Repository
public class LocalDiskImageStorage implements ImageStorage {

    private final Path imagesRoot;
    private final Clock clock;

    @Autowired
    public LocalDiskImageStorage(@Value("${popcon.upload.dir:./uploads}") String dir) {
        this(Path.of(dir), Clock.system(Policy.ZONE));
    }

    LocalDiskImageStorage(Path dir, Clock clock) {
        this.imagesRoot = dir.toAbsolutePath().normalize().resolve("images");
        this.clock = clock;
    }

    @Override
    public UploadedImage store(byte[] bytes, ImageType type) throws IOException {
        UploadedImage image = new UploadedImage(YearMonth.now(clock), UUID.randomUUID(), type);
        Path target = resolve(image);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
        try {
            Files.write(temp, bytes);
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temp);
        }
        return image;
    }

    @Override
    public Optional<Resource> load(UploadedImage image) {
        Path path = resolve(image);
        return Files.isRegularFile(path) ? Optional.of(new FileSystemResource(path)) : Optional.empty();
    }

    /** UploadedImage는 숫자·UUID·정해진 확장자로만 이루어져 폴더 밖을 가리킬 수 없다 */
    private Path resolve(UploadedImage image) {
        return imagesRoot.resolve(image.relativePath());
    }
}
