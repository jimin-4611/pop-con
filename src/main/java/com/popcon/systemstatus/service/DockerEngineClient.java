package com.popcon.systemstatus.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * [A] Docker 엔진 API를 유닉스 소켓으로 부른다. 소켓은 compose.scale.yaml로 띄웠을 때만 컨테이너에 붙는다.
 * 요청이 드물어 요청마다 연결을 새로 열고 응답을 끝까지 읽는다 (HTTP/1.0).
 * 데몬이 멈춰도 요청 스레드가 묶이지 않게 요청 하나를 {@link #RESPONSE_TIMEOUT} 안에 끝내지 못하면 끊는다.
 */
@Component
public class DockerEngineClient {
    public record Response(int status, String body) {}

    /** 컨테이너 중지는 Docker가 종료 대기(ServerControlService, 15초)를 마친 뒤에 답하므로 그보다 길게 둔다 */
    static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(30);

    private final Path socket;
    private final Duration timeout;

    @Autowired
    public DockerEngineClient(@Value("${popcon.system-status.docker-socket:/var/run/docker.sock}") String socket) {
        this(Path.of(socket), RESPONSE_TIMEOUT);
    }

    DockerEngineClient(Path socket, Duration timeout) {
        this.socket = socket;
        this.timeout = timeout;
    }

    public boolean available() {
        return Files.exists(socket) && Files.isReadable(socket) && Files.isWritable(socket);
    }

    public Response get(String path) throws IOException {
        return call("GET", path, null);
    }

    public Response post(String path) throws IOException {
        return call("POST", path, null);
    }

    public Response post(String path, String jsonBody) throws IOException {
        return call("POST", path, jsonBody);
    }

    public Response delete(String path) throws IOException {
        return call("DELETE", path, null);
    }

    private Response call(String method, String path, String jsonBody) throws IOException {
        byte[] body = jsonBody == null ? new byte[0] : jsonBody.getBytes(StandardCharsets.UTF_8);
        String head = method + " " + path + " HTTP/1.0\r\nHost: docker\r\n"
                + (jsonBody == null ? "" : "Content-Type: application/json\r\n")
                + "Content-Length: " + body.length + "\r\n\r\n";
        long deadline = System.nanoTime() + timeout.toNanos();
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX);
             Selector selector = Selector.open()) {
            channel.connect(UnixDomainSocketAddress.of(socket));
            // 블로킹 읽기에는 시간 제한을 걸 수 없어(유닉스 소켓 채널은 SO_TIMEOUT이 없다) 셀렉터로 기다린다
            channel.configureBlocking(false);
            SelectionKey key = channel.register(selector, SelectionKey.OP_WRITE);
            for (byte[] part : new byte[][] {head.getBytes(StandardCharsets.US_ASCII), body}) {
                ByteBuffer out = ByteBuffer.wrap(part);
                while (out.hasRemaining()) {
                    if (channel.write(out) == 0) await(selector, deadline);
                }
            }

            key.interestOps(SelectionKey.OP_READ);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ByteBuffer in = ByteBuffer.allocate(8192);
            while (true) {
                int read = channel.read(in);
                if (read == -1) break;
                if (read == 0) {
                    await(selector, deadline);
                    continue;
                }
                in.flip();
                bytes.write(in.array(), 0, in.limit());
                in.clear();
            }
            String raw = bytes.toString(StandardCharsets.UTF_8);
            int split = raw.indexOf("\r\n\r\n");
            String[] statusLine = raw.substring(0, Math.max(0, raw.indexOf("\r\n"))).split(" ");
            if (split < 0 || statusLine.length < 2) throw new IOException("Docker 응답을 읽지 못했습니다");
            return new Response(Integer.parseInt(statusLine[1]), raw.substring(split + 4));
        }
    }

    private void await(Selector selector, long deadline) throws IOException {
        long leftMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (leftMs <= 0) {
            throw new SocketTimeoutException("Docker가 " + timeout.toMillis() + "ms 안에 응답하지 않았습니다");
        }
        selector.select(leftMs);
        selector.selectedKeys().clear();
    }
}
