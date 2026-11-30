package com.popcon.upload.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** [공통] 이미지 주소 규칙: 외부 http(s) 또는 우리 업로드 경로만 */
class ImageUrlsTest {
    private static final String UPLOADED = "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png";

    @ParameterizedTest
    @ValueSource(strings = {
            "https://img.example.com/a.jpg",
            "http://img.example.com/a.jpg?w=300",
            UPLOADED,
            "/uploads/images/2026/01/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.jpg",
            "/uploads/images/2026/12/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.webp"})
    void 외부_http_https_주소와_업로드_경로를_받는다(String url) {
        assertThat(ImageUrls.isAllowed(url)).as(url).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "data:image/png;base64,iVBORw0KGgo=",
            "//evil.example.com/a.png",
            "/\\evil.example.com/a.png",
            "ftp://example.com/a.png",
            "https://",
            "https://img.example.com/a b.jpg",
            "https://img.example.com/a.jpg\n",
            "/uploads/images/../../etc/passwd",
            "/uploads/images/2026/11/../3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png",
            "../uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png",
            "uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png",
            "/uploads/images/2026/13/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png",
            "/uploads/images/2026/11/3F2A9C4E-5B1D-4E8F-9A7B-1C2D3E4F5A6B.png",
            "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.svg",
            "/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png?x=1",
            "/uploads/images/2026/11/poster.png",
            "/popspot/index.html",
            "/api/admin/members",
            ""})
    void 그_밖의_주소는_막는다(String url) {
        assertThat(ImageUrls.isAllowed(url)).as(url).isFalse();
    }

    @Test
    void 비어_있으면_허용하지_않는다() {
        assertThat(ImageUrls.isAllowed(null)).isFalse();
    }

    @Test
    void 포스터_출처는_업로드와_외부_주소를_구분한다() {
        assertThat(ImageUrls.posterSource(UPLOADED)).isEqualTo("UPLOAD");
        assertThat(ImageUrls.posterSource("https://img.example.com/a.jpg")).isEqualTo("API_URL");
        assertThat(ImageUrls.posterSource(null)).isEqualTo("NONE");
    }

    @Test
    void 업로드_경로를_읽고_다시_만들면_같은_주소다() {
        UploadedImage image = UploadedImage.parseUrl(UPLOADED).orElseThrow();

        assertThat(image.type()).isEqualTo(ImageType.PNG);
        assertThat(image.url()).isEqualTo(UPLOADED);
    }
}
