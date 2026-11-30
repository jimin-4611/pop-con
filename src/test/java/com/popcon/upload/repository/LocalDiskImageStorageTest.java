package com.popcon.upload.repository;

import com.popcon.common.constant.Policy;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** [공통] 이미지 업로드 디스크 저장: images/yyyy/MM/uuid.확장자 아래에만 쓰고, 그 파일만 읽는다 */
class LocalDiskImageStorageTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final Clock NOV_2026 = Clock.fixed(Instant.parse("2026-11-30T16:00:00Z"), Policy.ZONE);

    @TempDir
    Path dir;

    @Test
    void 서울_기준_연월_폴더에_새_이름으로_저장하고_임시_파일을_남기지_않는다() throws Exception {
        LocalDiskImageStorage storage = new LocalDiskImageStorage(dir, NOV_2026);

        UploadedImage image = storage.store(PNG, ImageType.PNG);

        // 2026-11-30T16:00Z는 서울로 12월 1일
        assertThat(image.url()).startsWith("/uploads/images/2026/12/").endsWith(".png");
        Path file = dir.resolve("images").resolve(image.relativePath());
        assertThat(file).hasBinaryContent(PNG);
        try (Stream<Path> files = Files.list(file.getParent())) {
            assertThat(files).containsExactly(file);
        }
    }

    @Test
    void 저장한_파일을_다시_읽는다() throws Exception {
        LocalDiskImageStorage storage = new LocalDiskImageStorage(dir, NOV_2026);
        UploadedImage image = storage.store(PNG, ImageType.PNG);

        assertThat(storage.load(UploadedImage.parseUrl(image.url()).orElseThrow()))
                .hasValueSatisfying(resource -> assertThat(resource.exists()).isTrue());
    }

    @Test
    void 없는_파일과_다른_형식은_찾지_않는다() throws Exception {
        LocalDiskImageStorage storage = new LocalDiskImageStorage(dir, NOV_2026);
        UploadedImage image = storage.store(PNG, ImageType.PNG);

        assertThat(storage.load(new UploadedImage(image.month(), UUID.randomUUID(), ImageType.PNG))).isEmpty();
        assertThat(storage.load(new UploadedImage(image.month(), image.id(), ImageType.JPEG))).isEmpty();
    }
}
