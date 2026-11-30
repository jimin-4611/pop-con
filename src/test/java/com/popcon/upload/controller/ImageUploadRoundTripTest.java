package com.popcon.upload.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.member.domain.Member;
import com.popcon.member.security.LoginMember;
import com.popcon.upload.repository.ImageUploadRateRepository;
import com.popcon.upload.repository.LocalDiskImageStorage;
import com.popcon.upload.service.ImageUploadService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.MultipartAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * [공통] 실제 Tomcat에서 업로드 → 받은 주소로 다시 내려받기까지. 서비스·디스크 저장소·내려주기 컨트롤러는 진짜를 쓰고,
 * Redis 횟수 제한만 가짜로 둔다. 로그인은 관계자 회원을 요청마다 SecurityContext에 넣어 흉내 낸다.
 */
@SpringBootTest(classes = ImageUploadRoundTripTest.App.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ImageUploadRoundTripTest {
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    @TempDir
    static Path uploads;

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("popcon.upload.dir", () -> uploads.toString());
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({PropertyPlaceholderAutoConfiguration.class, ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, MultipartAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class})
    @Import({ImageUploadController.class, UploadedImageController.class, ImageUploadService.class, LocalDiskImageStorage.class})
    static class App implements WebMvcConfigurer {
        @Bean
        ImageUploadRateRepository imageUploadRateRepository() {
            ImageUploadRateRepository rate = mock(ImageUploadRateRepository.class);
            when(rate.tryAcquire(anyLong(), anyLong())).thenReturn(true);
            return rate;
        }

        @Bean
        Filter partnerLogin() {
            Member member = new Member();
            member.setMemberId(3L);
            member.setLoginId("demo_partner");
            member.setPassword("x");
            member.setRole("ROLE_PARTNER");
            member.setStatus("ACTIVE");
            LoginMember partner = new LoginMember(member, true);
            return (request, response, chain) -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(partner, null, partner.getAuthorities()));
                try {
                    chain.doFilter(request, response);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
        }

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new AuthenticationPrincipalArgumentResolver());
        }
    }

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> upload(String filename, String contentType, byte[] bytes) throws IOException, InterruptedException {
        String boundary = "roundtrip";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(bytes);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/uploads/images"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    void 올린_이미지를_받은_주소로_다시_내려받는다() throws Exception {
        HttpResponse<String> uploaded = upload("../../evil.html", "text/html", PNG);

        assertThat(uploaded.statusCode()).isEqualTo(201);
        String url = (String) new ObjectMapper().readValue(uploaded.body(), Map.class).get("url");
        assertThat(url).matches("/uploads/images/\\d{4}/\\d{2}/[0-9a-f-]{36}\\.png");
        try (var files = Files.walk(uploads)) {
            assertThat(files.filter(Files::isRegularFile)).singleElement()
                    .satisfies(file -> assertThat(file.toString()).endsWith(".png").doesNotContain("evil"));
        }

        HttpResponse<byte[]> image = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + url)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(image.statusCode()).isEqualTo(200);
        assertThat(image.body()).isEqualTo(PNG);
        assertThat(image.headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(image.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    }

    @Test
    void 이미지가_아닌_파일은_400과_코드() throws Exception {
        HttpResponse<String> response = upload("poster.png", "image/png", "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(new ObjectMapper().readValue(response.body(), Map.class)).containsEntry("code", "INVALID_IMAGE");
    }
}
