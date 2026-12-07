package com.popcon.systemstatus.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.member.service.AdminGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [A] 관리자 서버 제어: 마지막 한 대 보호 */
class ServerControlServiceTest {

    private static final long ADMIN_ID = 1L;

    private DockerEngineClient docker;
    private ServerControlService service;

    @BeforeEach
    void setUp() {
        docker = mock(DockerEngineClient.class);
        when(docker.available()).thenReturn(true);
        service = new ServerControlService(docker, new ObjectMapper(), mock(AdminGuard.class));
    }

    @Test
    void 꺼진_마지막_한_대도_지울_수_없다() throws IOException {
        containers(container("a1", "spring", false));

        ResponseStatusException e = catchThrowableOfType(ResponseStatusException.class,
                () -> service.delete("a1", ADMIN_ID));

        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        verify(docker, never()).delete(anyString());
    }

    @Test
    void 켜진_마지막_한_대는_꺼진_서버가_남아_있어도_지울_수_없다() throws IOException {
        containers(container("a1", "spring", true), container("a2", "spring", false));

        ResponseStatusException e = catchThrowableOfType(ResponseStatusException.class,
                () -> service.delete("a1", ADMIN_ID));

        assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        verify(docker, never()).delete(anyString());
    }

    @Test
    void 같은_서비스가_두_대_이상이면_꺼진_서버를_지운다() throws IOException {
        containers(container("a1", "spring", true), container("a2", "spring", false));

        service.delete("a2", ADMIN_ID);

        verify(docker, timeout(2000)).delete("/containers/a2?v=1");
    }

    /** 이 서버의 Compose 프로젝트 조회와 컨테이너 목록 응답을 정한다 */
    private void containers(String... containers) throws IOException {
        when(docker.get(anyString())).thenAnswer(inv -> {
            String path = inv.getArgument(0);
            if (path.startsWith("/containers/json")) {
                return new DockerEngineClient.Response(200, "[" + String.join(",", containers) + "]");
            }
            return new DockerEngineClient.Response(200,
                    "{\"Config\":{\"Labels\":{\"com.docker.compose.project\":\"popcon\"}}}");
        });
        when(docker.delete(anyString())).thenReturn(new DockerEngineClient.Response(204, ""));
        when(docker.post(anyString())).thenReturn(new DockerEngineClient.Response(204, ""));
    }

    private static String container(String id, String service, boolean running) {
        return "{\"Id\":\"" + id + "\",\"Names\":[\"/popcon-" + service + "-" + id + "\"],"
                + "\"State\":\"" + (running ? "running" : "exited") + "\",\"Status\":\"\","
                + "\"Labels\":{\"com.docker.compose.service\":\"" + service + "\"}}";
    }
}
