package com.popcon.common.config;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.web.ServerProperties;
import org.springframework.boot.autoconfigure.web.embedded.TomcatWebServerFactoryCustomizer;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [공통] cluster 프로필의 X-Forwarded-For 신뢰 범위 (application-cluster.yaml, POPCON_TRUSTED_PROXIES).
 * 실제 Tomcat을 띄워 request.getRemoteAddr()가 무엇이 되는지 본다 (로그인 IP 제한·상품 클릭 중복 제거가 이 값을 쓴다).
 */
class TrustedProxyConfigTest {

    @Test
    void 기본_구성은_아무_프록시도_믿지_않아_위조한_X_Forwarded_For를_무시한다() throws Exception {
        assertThat(remoteAddrSeenBySpring(null, "10.8.0.1")).isEqualTo("127.0.0.1");
        assertThat(remoteAddrSeenBySpring(null, "10.6.1.1, 127.0.0.1")).isEqualTo("127.0.0.1");
    }

    @Test
    void 믿는_프록시에서_온_요청은_X_Forwarded_For의_클라이언트_주소를_쓴다() throws Exception {
        assertThat(remoteAddrSeenBySpring("127\\.0\\.0\\.1", "203.0.113.7")).isEqualTo("203.0.113.7");
    }

    @Test
    void 믿는_프록시_뒤라도_믿지_않는_주소_앞에_붙은_값은_쓰지_않는다() throws Exception {
        // 클라이언트가 위조 값을 넣고 프록시가 이어 붙인 경우: 오른쪽부터 처음 만나는 믿지 않는 주소가 클라이언트다
        assertThat(remoteAddrSeenBySpring("127\\.0\\.0\\.1", "6.6.6.6, 203.0.113.7")).isEqualTo("203.0.113.7");
    }

    /** application-cluster.yaml의 server.* 설정으로 Tomcat을 띄우고, 127.0.0.1에서 X-Forwarded-For를 붙여 요청한다 */
    private static String remoteAddrSeenBySpring(String trustedProxies, String forwardedFor) throws Exception {
        StandardEnvironment environment = clusterEnvironment(trustedProxies);
        ServerProperties server = Binder.get(environment).bind("server", ServerProperties.class)
                .orElseGet(ServerProperties::new);
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        factory.setAddress(java.net.InetAddress.getLoopbackAddress());
        new TomcatWebServerFactoryCustomizer(environment, server).customize(factory);

        WebServer web = factory.getWebServer(context ->
                context.addServlet("remote", new HttpServlet() {
                    @Override
                    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
                        response.getWriter().write(request.getRemoteAddr());
                    }
                }).addMapping("/"));
        web.start();
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + web.getPort() + "/"))
                    .header("X-Forwarded-For", forwardedFor)
                    .GET().build();
            return client.send(request, HttpResponse.BodyHandlers.ofString()).body();
        } finally {
            web.stop();
        }
    }

    private static StandardEnvironment clusterEnvironment(String trustedProxies) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        MutablePropertySources sources = environment.getPropertySources();
        // 이 PC의 환경변수에 POPCON_TRUSTED_PROXIES가 있어도 결과가 바뀌지 않게 설정 파일 값만 쓴다
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        if (trustedProxies != null) {
            sources.addFirst(new MapPropertySource("test", Map.of("POPCON_TRUSTED_PROXIES", trustedProxies)));
        }
        for (PropertySource<?> yaml : new YamlPropertySourceLoader()
                .load("cluster", new ClassPathResource("application-cluster.yaml"))) {
            sources.addLast(yaml);
        }
        return environment;
    }
}
