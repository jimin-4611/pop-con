package com.popcon.upload.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.constant.Policy;
import com.popcon.upload.dto.ImageUploadResponse;
import com.popcon.upload.service.ImageUploadException.Reason;
import com.popcon.upload.service.ImageUploadService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * [공통] 실제 Tomcat + application.yaml의 multipart 설정으로 올린다.
 * Policy.UPLOAD_IMAGE_MAX_BYTES 크기는 서비스까지 닿고, 그보다 크면 multipart 단계에서 413 한국어 메시지가 나야 한다.
 */
@SpringBootTest(classes = ImageUploadLimitTest.UploadApp.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ImageUploadLimitTest {

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({PropertyPlaceholderAutoConfiguration.class, ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class, WebMvcAutoConfiguration.class, MultipartAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class})
    @Import(ImageUploadController.class)
    static class UploadApp implements WebMvcConfigurer {
        @Bean
        ImageUploadService imageUploadService() {
            return mock(ImageUploadService.class);
        }

        @Override
        public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
            resolvers.add(new AuthenticationPrincipalArgumentResolver());
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    ImageUploadService service;

    private HttpResponse<String> upload(int size) throws IOException, InterruptedException {
        String boundary = "uploadboundary";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"poster.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        body.write(new byte[size]);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/uploads/images"))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    @Test
    void 한도_크기의_파일은_서비스까지_닿는다() throws Exception {
        when(service.upload(any(), any())).thenReturn(new ImageUploadResponse("/uploads/images/x"));

        assertThat(upload(Policy.UPLOAD_IMAGE_MAX_BYTES).statusCode()).isEqualTo(201);
    }

    @Test
    void 한도를_넘는_파일은_413과_한국어_메시지() throws Exception {
        HttpResponse<String> response = upload(Policy.UPLOAD_IMAGE_MAX_BYTES + 1024);

        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(new ObjectMapper().readValue(response.body(), Map.class))
                .containsEntry("message", Reason.TOO_LARGE.message())
                .containsEntry("code", Reason.TOO_LARGE.name());
    }
}
