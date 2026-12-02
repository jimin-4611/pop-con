package com.popcon.upload.service;

import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.mapper.UploadedImageMapper;
import com.popcon.upload.repository.LocalDiskImageStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [공통] 디스크에 남은 업로드 이미지를 DB로 옮기기: 없는 것만, 형식이 맞는 것만, 주소는 그대로 */
class DiskImageImporterTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path dir;

    @Test
    void DB에_없는_이미지만_같은_키로_옮긴다() throws IOException {
        LocalDiskImageStorage disk = new LocalDiskImageStorage(dir.toString());
        UploadedImage fresh = disk.store(PNG, ImageType.PNG);
        UploadedImage already = disk.store(WEBP, ImageType.WEBP);
        UploadedImageMapper mapper = mock(UploadedImageMapper.class);
        when(mapper.existsByFileKey(already.relativePath())).thenReturn(true);
        when(mapper.insert(anyString(), anyString(), any(), any())).thenReturn(1);

        int imported = new DiskImageImporter(disk, mapper).importAll();

        assertThat(imported).isEqualTo(1);
        verify(mapper).insert(eq(fresh.relativePath()), eq("image/png"), eq(PNG), isNull());
        verify(mapper, never()).insert(eq(already.relativePath()), anyString(), any(), any());
    }

    @Test
    void 이름_모양이_다르거나_내용이_확장자와_다른_파일은_옮기지_않는다() throws IOException {
        Path month = dir.resolve("images/2026/11");
        Files.createDirectories(month);
        Files.writeString(month.resolve("secret.png"), "secret");
        Files.write(month.resolve("3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png"), WEBP);
        UploadedImageMapper mapper = mock(UploadedImageMapper.class);

        int imported = new DiskImageImporter(new LocalDiskImageStorage(dir.toString()), mapper).importAll();

        assertThat(imported).isZero();
        verify(mapper, never()).insert(anyString(), anyString(), any(), any());
    }

    @Test
    void 폴더가_없으면_아무것도_하지_않는다() throws IOException {
        UploadedImageMapper mapper = mock(UploadedImageMapper.class);

        assertThat(new DiskImageImporter(new LocalDiskImageStorage(dir.resolve("none").toString()), mapper).importAll()).isZero();
    }
}
