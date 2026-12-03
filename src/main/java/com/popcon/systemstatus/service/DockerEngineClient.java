package com.popcon.systemstatus.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * [A] Docker 엔진 API를 유닉스 소켓으로 부른다. 소켓은 compose.scale.yaml로 띄웠을 때만 컨테이너에 붙는다.
 * 요청이 드물어 요청마다 연결을 새로 열고 응답을 끝까지 읽는다 (HTTP/1.0).
 */
@Component
public class DockerEngineClient {
    public record Response(int status, String body) {}

    private final Path socket;

    public DockerEngineClient(@Value("${popcon.system-status.docker-socket:/var/run/docker.sock}") String socket) {
        this.socket = Path.of(socket);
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
        try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            channel.connect(UnixDomainSocketAddress.of(socket));
            for (byte[] part : new byte[][] {head.getBytes(StandardCharsets.US_ASCII), body}) {
                ByteBuffer out = ByteBuffer.wrap(part);
                while (out.hasRemaining()) channel.write(out);
            }

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ByteBuffer in = ByteBuffer.allocate(8192);
            while (channel.read(in) != -1) {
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
}
