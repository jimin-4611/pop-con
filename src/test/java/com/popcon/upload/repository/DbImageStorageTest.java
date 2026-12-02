package com.popcon.upload.repository;

import com.popcon.common.constant.Policy;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.domain.UploadedImageData;
import com.popcon.upload.mapper.UploadedImageMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [공통] DB 이미지 저장소: 같은 주소 모양으로 저장하고, 주소로 다시 읽는다 */
class DbImageStorageTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final Clock DEC_2026 = Clock.fixed(Instant.parse("2026-12-02T03:00:00Z"), Policy.ZONE);

    private final UploadedImageMapper mapper = mock(UploadedImageMapper.class);
    private final DbImageStorage storage = new DbImageStorage(mapper, DEC_2026);

    @Test
    void 저장하면_주소_모양의_키와_형식_올린_회원을_DB에_넣는다() throws IOException {
        when(mapper.insert(anyString(), anyString(), any(), any())).thenReturn(1);

        UploadedImage image = storage.store(PNG, ImageType.PNG, 7L);

        assertThat(image.month()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(image.url()).matches("/uploads/images/2026/12/[0-9a-f-]{36}\\.png");
        assertThat(UploadedImage.parseUrl(image.url())).contains(image);
        verify(mapper).insert(eq(image.relativePath()), eq("image/png"), eq(PNG), eq(7L));
    }

    @Test
    void DB에_들어가지_않으면_저장_실패() {
        when(mapper.insert(anyString(), anyString(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> storage.store(PNG, ImageType.PNG, 7L)).isInstanceOf(IOException.class);
    }

    @Test
    void 주소로_저장된_내용을_읽고_없으면_빈값() throws IOException {
        UploadedImage saved = UploadedImage.parseUrl("/uploads/images/2026/12/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png").orElseThrow();
        UploadedImage missing = UploadedImage.parseUrl("/uploads/images/2026/12/00000000-0000-4000-8000-000000000000.png").orElseThrow();
        UploadedImageData row = new UploadedImageData();
        row.setData(PNG);
        when(mapper.findDataByFileKey(saved.relativePath())).thenReturn(row);

        assertThat(storage.load(saved).orElseThrow().getContentAsByteArray()).isEqualTo(PNG);
        assertThat(storage.load(missing)).isEmpty();
    }
}
