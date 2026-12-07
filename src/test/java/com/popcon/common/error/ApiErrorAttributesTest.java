package com.popcon.common.error;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.dto.PageRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [공통] 컨트롤러가 잡지 않은 /api 오류도 {"message"} 한 가지 모양으로 나간다 (BBA-7, BBB-10, BBE-8, BBF-21).
 * MockMvc는 /error로 넘기지 않으므로 실제 Tomcat + Spring MVC 오류 처리(/error)로 확인한다.
 */
class ApiErrorAttributesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static ConfigurableApplicationContext app;
    private static HttpClient client;
    private static int port;

    @BeforeAll
    static void start() {
        app = new SpringApplicationBuilder(TestApp.class)
                .web(WebApplicationType.SERVLET)
                .properties("server.port=0", "server.address=127.0.0.1", "spring.main.banner-mode=off",
                        "spring.config.location=optional:classpath:/none/")
                .run();
        port = ((ServletWebServerApplicationContext) app).getWebServer().getPort();
        client = HttpClient.newHttpClient();
    }

    @AfterAll
    static void stop() {
        client.close();
        app.close();
    }

    @Test
    void 깨진_JSON_본문은_400과_안내_문구() throws Exception {
        Reply reply = post("/api/t/body", "{bad");
        assertThat(reply.status).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("요청 내용을 읽을 수 없어요. 입력 형식을 확인해 주세요.");
        assertThat(reply.body.has("timestamp")).isFalse();
    }

    @Test
    void 빈_본문도_같은_안내_문구() throws Exception {
        Reply reply = post("/api/t/body", "");
        assertThat(reply.status).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("요청 내용을 읽을 수 없어요. 입력 형식을 확인해 주세요.");
    }

    @Test
    void 형식이_틀린_파라미터는_이름만_알리고_내부_메시지는_내보내지_않는다() throws Exception {
        Reply query = get("/api/t/num?page=abc");
        assertThat(query.status).isEqualTo(400);
        assertThat(query.message()).isEqualTo("'page' 값의 형식이 올바르지 않아요.");

        Reply path = get("/api/t/items/abc");
        assertThat(path.status).isEqualTo(400);
        assertThat(path.message()).isEqualTo("'id' 값의 형식이 올바르지 않아요.").doesNotContain("For input string");

        Reply model = get("/api/t/page?page=abc");
        assertThat(model.status).isEqualTo(400);
        assertThat(model.message()).isEqualTo("'page' 값의 형식이 올바르지 않아요.");
    }

    @Test
    void 빠진_파라미터는_이름을_알린다() throws Exception {
        Reply reply = get("/api/t/num");
        assertThat(reply.status).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("'page' 값이 빠졌어요.");
    }

    @Test
    void ResponseStatusException은_코드에_적은_reason을_쓴다() throws Exception {
        Reply reply = get("/api/t/reason");
        assertThat(reply.status).isEqualTo(400);
        assertThat(reply.message()).isEqualTo("질문은 1~500자로 입력해 주세요.");
    }

    @Test
    void reason_없는_404는_찾을_수_없다는_문구() throws Exception {
        Reply reply = get("/api/t/missing");
        assertThat(reply.status).isEqualTo(404);
        assertThat(reply.message()).isEqualTo("요청한 정보를 찾을 수 없어요.");
    }

    @Test
    void 처리_중_오류는_예외_내용을_숨긴다() throws Exception {
        Reply reply = get("/api/t/boom");
        assertThat(reply.status).isEqualTo(500);
        assertThat(reply.message()).isEqualTo("요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.");
        assertThat(reply.raw).doesNotContain("secret");
    }

    @Test
    void 없는_API_주소는_기본_본문을_유지한다_화면이_꺼진_기능을_구분한다() throws Exception {
        Reply reply = get("/api/no-such-endpoint");
        assertThat(reply.status).isEqualTo(404);
        assertThat(reply.body.has("message")).isFalse();
        assertThat(reply.body.path("path").asText()).isEqualTo("/api/no-such-endpoint");
    }

    @Test
    void 빠진_파일_파트는_파트_이름을_알린다() {
        assertThat(ApiErrorAttributes.messageFor(new MissingServletRequestPartException("image"), 400))
                .isEqualTo("'image' 파일이 빠졌어요.");
    }

    private static Reply get(String path) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).GET().build());
    }

    private static Reply post(String path, String body) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    private static URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static Reply send(HttpRequest request) throws Exception {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(), response.body(), JSON.readTree(response.body()));
    }

    private record Reply(int status, String raw, JsonNode body) {
        String message() {
            return body.path("message").asText(null);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, ErrorMvcAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, JacksonAutoConfiguration.class})
    @Import({ApiErrorAttributes.class, TestController.class})
    static class TestApp {
    }

    @RestController
    static class TestController {
        @PostMapping("/api/t/body")
        Map<String, Object> body(@RequestBody Map<String, Object> body) {
            return body;
        }

        @GetMapping("/api/t/num")
        int num(@RequestParam("page") int page) {
            return page;
        }

        @GetMapping("/api/t/items/{id}")
        long item(@PathVariable("id") long id) {
            return id;
        }

        @GetMapping("/api/t/page")
        int page(@ModelAttribute PageRequest page) {
            return page.getPage();
        }

        @GetMapping("/api/t/reason")
        void reason() {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "질문은 1~500자로 입력해 주세요.");
        }

        @GetMapping("/api/t/missing")
        void missing() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        @GetMapping("/api/t/boom")
        void boom() {
            throw new IllegalStateException("secret internals");
        }
    }
}
