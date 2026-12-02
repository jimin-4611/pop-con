package com.popcon.upload.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.security.LoginMember;
import com.popcon.upload.domain.ImageType;
import com.popcon.upload.domain.UploadedImage;
import com.popcon.upload.repository.ImageStorage;
import com.popcon.upload.repository.ImageUploadRateRepository;
import com.popcon.upload.service.ImageUploadException.Reason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** [공통] 이미지 업로드 규칙: 관계자·관리자만, 형식은 파일 내용으로, 크기와 시간당 횟수 제한 */
class ImageUploadServiceTest {
    private static final long MEMBER = 7L;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16};
    private static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);

    private ImageStorage storage;
    private ImageUploadRateRepository rate;
    private ImageUploadService service;

    @BeforeEach
    void setUp() throws IOException {
        storage = mock(ImageStorage.class);
        rate = mock(ImageUploadRateRepository.class);
        service = new ImageUploadService(storage, rate);
        when(rate.tryAcquire(eq(MEMBER), anyLong())).thenReturn(true);
        when(storage.store(any(), any(), any())).thenAnswer(invocation -> new UploadedImage(
                YearMonth.of(2026, 11), UUID.fromString("3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b"), invocation.getArgument(1)));
    }

    private static LoginMember member(String role) {
        Member member = new Member();
        member.setMemberId(MEMBER);
        member.setLoginId("member" + MEMBER);
        member.setPassword("x");
        member.setNickname("관계자");
        member.setRole(role);
        member.setStatus("ACTIVE");
        return new LoginMember(member, true);
    }

    private static MockMultipartFile image(String filename, String contentType, byte[] bytes) {
        return new MockMultipartFile("image", filename, contentType, bytes);
    }

    private void assertRejected(LoginMember member, MockMultipartFile file, Reason reason) {
        assertThatThrownBy(() -> service.upload(member, file))
                .isInstanceOfSatisfying(ImageUploadException.class, e -> assertThat(e.reason()).isEqualTo(reason));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_PARTNER", "ROLE_ADMIN"})
    void 관계자와_관리자는_올리고_저장된_주소를_받는다(String role) throws IOException {
        var response = service.upload(member(role), image("poster.png", "image/png", PNG));

        assertThat(response.url()).isEqualTo("/uploads/images/2026/11/3f2a9c4e-5b1d-4e8f-9a7b-1c2d3e4f5a6b.png");
        verify(storage).store(eq(PNG), eq(ImageType.PNG), eq(MEMBER));
    }

    @Test
    void 일반_회원과_비로그인은_올릴_수_없다() {
        assertRejected(member("ROLE_USER"), image("a.png", "image/png", PNG), Reason.FORBIDDEN);
        assertRejected(null, image("a.png", "image/png", PNG), Reason.FORBIDDEN);
        verifyNoInteractions(storage, rate);
    }

    @Test
    void 형식은_파일_이름이나_헤더가_아니라_내용으로_정한다() throws IOException {
        service.upload(member("ROLE_PARTNER"), image("a.png", "image/png", JPEG));
        service.upload(member("ROLE_PARTNER"), image("a.gif", "application/octet-stream", WEBP));

        verify(storage).store(eq(JPEG), eq(ImageType.JPEG), eq(MEMBER));
        verify(storage).store(eq(WEBP), eq(ImageType.WEBP), eq(MEMBER));
    }

    @Test
    void 이미지로_꾸민_다른_파일은_거절하고_횟수도_세지_않는다() throws IOException {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        byte[] svg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(StandardCharsets.UTF_8);

        assertRejected(member("ROLE_PARTNER"), image("poster.png", "image/png", html), Reason.INVALID_IMAGE);
        assertRejected(member("ROLE_PARTNER"), image("poster.jpg", "image/jpeg", svg), Reason.INVALID_IMAGE);
        assertRejected(member("ROLE_PARTNER"), image("poster.png", "image/png", new byte[0]), Reason.INVALID_IMAGE);
        verify(storage, never()).store(any(), any(), any());
        verify(rate, never()).tryAcquire(anyLong(), anyLong());
    }

    @Test
    void 크기_한도를_넘으면_413() throws IOException {
        byte[] big = Arrays.copyOf(PNG, Policy.UPLOAD_IMAGE_MAX_BYTES + 1);

        assertRejected(member("ROLE_PARTNER"), image("big.png", "image/png", big), Reason.TOO_LARGE);
        verify(storage, never()).store(any(), any(), any());
    }

    @Test
    void 한도_크기까지는_받는다() throws IOException {
        byte[] max = Arrays.copyOf(PNG, Policy.UPLOAD_IMAGE_MAX_BYTES);

        service.upload(member("ROLE_PARTNER"), image("max.png", "image/png", max));

        verify(storage).store(eq(max), eq(ImageType.PNG), eq(MEMBER));
    }

    @Test
    void 시간당_횟수를_넘으면_저장하지_않고_429() throws IOException {
        when(rate.tryAcquire(eq(MEMBER), anyLong())).thenReturn(false);

        assertRejected(member("ROLE_PARTNER"), image("a.png", "image/png", PNG), Reason.RATE_LIMITED);
        verify(storage, never()).store(any(), any(), any());
    }

    @Test
    void 저장에_실패하면_500으로_알린다() throws IOException {
        when(storage.store(any(), any(), any())).thenThrow(new IOException("disk full"));

        assertRejected(member("ROLE_PARTNER"), image("a.png", "image/png", PNG), Reason.STORAGE_FAILED);
    }
}
