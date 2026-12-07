package com.popcon.systemstatus.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.SocketTimeoutException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** [A] Docker 엔진 소켓 호출 */
class DockerEngineClientTest {

    @TempDir
    Path dir;

    @Test
    void 응답을_끝까지_읽어_상태와_본문을_돌려준다() throws Exception {
        Path socket = dir.resolve("d.sock");
        try (ServerSocketChannel server = listen(socket)) {
            Thread.ofVirtual().start(() -> {
                try (SocketChannel client = server.accept()) {
                    client.read(ByteBuffer.allocate(1024));
                    client.write(ByteBuffer.wrap("HTTP/1.0 200 OK\r\nContent-Type: application/json\r\n\r\n[]"
                            .getBytes(StandardCharsets.US_ASCII)));
                } catch (Exception ignored) {
                }
            });

            DockerEngineClient.Response response =
                    new DockerEngineClient(socket, Duration.ofSeconds(5)).get("/containers/json");

            assertThat(response.status()).isEqualTo(200);
            assertThat(response.body()).isEqualTo("[]");
        }
    }

    @Test
    void 데몬이_응답하지_않으면_시간_제한_뒤에_끊는다() throws Exception {
        Path socket = dir.resolve("h.sock");
        CountDownLatch release = new CountDownLatch(1);
        try (ServerSocketChannel server = listen(socket)) {
            Thread.ofVirtual().start(() -> {
                try (SocketChannel ignored = server.accept()) {
                    release.await(10, TimeUnit.SECONDS); // 연결만 받고 아무것도 보내지 않는다
                } catch (Exception ignored) {
                }
            });
            DockerEngineClient client = new DockerEngineClient(socket, Duration.ofMillis(300));

            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> client.get("/containers/json"))
                            .isInstanceOf(SocketTimeoutException.class));
        } finally {
            release.countDown();
        }
    }

    private static ServerSocketChannel listen(Path socket) throws Exception {
        ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(socket));
        return server;
    }
}
