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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * [공통] 예전 이미지 업로드 저장 방식: popcon.upload.dir/images/yyyy/MM/uuid.확장자 파일.
 * 지금 업로드는 DbImageStorage(@Primary)가 받고, 이 클래스는 디스크에 남은 파일을 DB로 옮길 때(DiskImageImporter) 읽는다.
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

    /** 디스크에 남아 있는 이미지 목록. 정해진 주소 모양(yyyy/MM/uuid.확장자)인 파일만 돌려준다 */
    public List<UploadedImage> list() throws IOException {
        if (!Files.isDirectory(imagesRoot)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(imagesRoot, 3)) {
            return files.filter(Files::isRegularFile)
                    .map(path -> imagesRoot.relativize(path).toString().replace('\\', '/'))
                    .map(relative -> UploadedImage.parseUrl(UploadedImage.URL_PREFIX + relative))
                    .flatMap(Optional::stream)
                    .toList();
        }
    }

    /** UploadedImage는 숫자·UUID·정해진 확장자로만 이루어져 폴더 밖을 가리킬 수 없다 */
    private Path resolve(UploadedImage image) {
        return imagesRoot.resolve(image.relativePath());
    }
}
