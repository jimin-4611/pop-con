package com.popcon.upload.controller;

import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.repository.LocalDiskImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** [공통] 올린 이미지 내려주기: 정해진 주소만, 형식에 맞는 Content-Type, nosniff, 오래 캐시 */
class UploadedImageControllerTest {
    private static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path dir;

    private LocalDiskImageStorage storage;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        storage = new LocalDiskImageStorage(dir.toString());
        mvc = MockMvcBuilders.standaloneSetup(new UploadedImageController(storage)).build();
    }

    @Test
    void 저장한_이미지를_형식에_맞는_Content_Type으로_내려준다() throws Exception {
        UploadedImage image = storage.store(WEBP, ImageType.WEBP);

        mvc.perform(get(image.url()))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/webp"))
                .andExpect(content().bytes(WEBP))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", containsString("max-age=31536000")))
                .andExpect(header().string("Cache-Control", containsString("immutable")));
    }

    @Test
    void 없는_이미지는_404() throws Exception {
        mvc.perform(get("/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/uploads/images/2026/11/secret.png",
            "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.svg",
            "/uploads/images/2026/11/3F2A9C4E-5B1D-4E8F-9A7B-1C2D3E4F5A6B.png",
            "/uploads/images/2026/13/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png",
            "/uploads/images/2026/11/.upload-123.tmp"})
    void 정해진_모양이_아닌_주소는_파일이_있어도_404(String url) throws Exception {
        Path month = dir.resolve("images/2026/11");
        Files.createDirectories(month);
        Files.writeString(month.resolve("secret.png"), "secret");
        Files.writeString(month.resolve(".upload-123.tmp"), "partial");

        mvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void 폴더_밖을_가리키는_경로는_404() throws Exception {
        Files.writeString(dir.resolve("secret.png"), "secret");

        mvc.perform(get(URI.create("/uploads/images/2026/11/..%2F..%2F..%2Fsecret.png"))).andExpect(status().isNotFound());
        mvc.perform(get(URI.create("/uploads/images/2026/11/%2E%2E%2Fsecret.png"))).andExpect(status().isNotFound());
    }
}
