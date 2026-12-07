package com.popcon.systemstatus.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.popcon.member.service.AdminGuard;
import com.popcon.systemstatus.dto.ManagedServers;
import com.popcon.systemstatus.dto.ManagedServers.Server;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * [A] 관리자 콘솔에서 서버를 켜고 끈다. 이 서버와 같은 Compose 프로젝트의 컨테이너만 다룬다.
 * 켜고 끄고 만들고 지울 수 있는 것은 여러 대로 띄울 수 있는 서비스(예매 앱, 결제 서버)뿐이고, 마지막 한 대는 끄거나 지우지 못한다.
 * 켜기·끄기·생성·삭제 직전에 처리자가 지금도 활동 중인 관리자인지 DB로 다시 확인한다 (AGENTS.md 7장, AdminGuard). 목록 조회는 세션 권한만 본다.
 */
@Service
public class ServerControlService {
    public enum Action { START, STOP, RESTART }

    private static final Logger log = LoggerFactory.getLogger(ServerControlService.class);
    /** 여러 대로 띄워도 되는 서비스. 데이터를 가진 서버(redis 등)와 모의 PG는 콘솔에서 건드리지 않는다 */
    private static final Set<String> CONTROLLABLE = Set.of("spring", "payment");
    private static final String PROJECT_LABEL = "com.docker.compose.project";
    private static final String SERVICE_LABEL = "com.docker.compose.service";
    private static final String NUMBER_LABEL = "com.docker.compose.container-number";
    /** 한 서비스에 둘 수 있는 최대 대수 (꺼진 것 포함). 대당 메모리 0.3~0.7GB를 쓰므로 한 PC에서 감당할 만큼만 둔다 */
    private static final int MAX_PER_SERVICE = 6;
    /**
     * 중지할 때 컨테이너가 스스로 끝나기를 기다리는 시간 (초). 지나면 Docker가 강제로 끝낸다.
     * Spring이 처리 중인 요청을 기다리는 시간(compose.scale.yaml에서 10초)보다 길게 둔다
     */
    private static final int STOP_GRACE_SECONDS = 15;

    private final DockerEngineClient docker;
    private final ObjectMapper json;
    private final AdminGuard adminGuard;
    private final String hostname = hostname();
    private volatile String project;

    public ServerControlService(DockerEngineClient docker, ObjectMapper json, AdminGuard adminGuard) {
        this.docker = docker;
        this.json = json;
        this.adminGuard = adminGuard;
    }

    public ManagedServers list() {
        if (!docker.available()) {
            return ManagedServers.unavailable("이 서버는 Docker에 연결되어 있지 않아요. compose.scale.yaml을 함께 써서 띄우면 켜고 끌 수 있어요.");
        }
        try {
            return new ManagedServers(true, null, servers());
        } catch (IOException | RuntimeException e) {
            log.warn("[A] 서버 목록 조회 실패: {}", e.getMessage());
            return ManagedServers.unavailable("Docker에서 서버 목록을 읽지 못했어요.");
        }
    }

    /** 요청만 보내고 바로 돌아온다. 중지는 몇 초 걸리고, 이 서버 자신을 끄는 경우 응답을 먼저 내보내야 한다 */
    public void act(String containerId, Action action, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        if (!docker.available()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이 서버는 Docker에 연결되어 있지 않아요.");
        List<Server> servers;
        try {
            servers = servers();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Docker에서 서버 목록을 읽지 못했어요.");
        }
        Server target = servers.stream().filter(server -> server.id().equals(containerId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "서버를 찾을 수 없어요."));
        if (!target.controllable()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "콘솔에서 켜고 끌 수 없는 서버예요.");
        if (action == Action.START && target.running()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 켜져 있어요.");
        if (action != Action.START && !target.running()) throw new ResponseStatusException(HttpStatus.CONFLICT, "꺼져 있는 서버예요.");
        long running = servers.stream().filter(server -> server.service().equals(target.service()) && server.running()).count();
        if (action == Action.STOP && running <= 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "마지막 한 대는 끌 수 없어요.");
        }

        String path = "/containers/" + target.id() + switch (action) {
            case START -> "/start";
            case STOP -> "/stop?t=" + STOP_GRACE_SECONDS;
            case RESTART -> "/restart?t=" + STOP_GRACE_SECONDS;
        };
        log.info("[A] 서버 제어 {} {} (관리자 memberId={})", action, target.name(), adminId);
        Thread.ofVirtual().name("server-control").start(() -> {
            try {
                DockerEngineClient.Response response = docker.post(path);
                if (response.status() >= 400) log.warn("[A] 서버 제어 실패 {} {}: {}", action, target.name(), response.body());
            } catch (IOException | RuntimeException e) {
                // 자기 자신을 끄면 응답을 받기 전에 끝난다
                log.warn("[A] 서버 제어 응답 없음 {} {}: {}", action, target.name(), e.getMessage());
            }
        });
    }

    /**
     * 같은 서비스의 기존 컨테이너 설정(이미지·환경 변수·볼륨·네트워크)을 그대로 본떠 한 대를 더 만들고 켠다.
     * Compose 라벨도 이어받으므로 'docker compose down'으로 함께 정리된다.
     */
    public Server create(String service, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        if (!docker.available()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이 서버는 Docker에 연결되어 있지 않아요.");
        if (!CONTROLLABLE.contains(service)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "콘솔에서 만들 수 없는 서버예요.");
        try {
            List<Server> same = servers().stream().filter(server -> server.service().equals(service)).toList();
            if (same.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "본뜰 서버가 없어요.");
            if (same.size() >= MAX_PER_SERVICE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "한 서비스에 " + MAX_PER_SERVICE + "대까지만 둘 수 있어요.");
            }
            Server source = same.stream().filter(Server::running).findFirst().orElse(same.get(0));
            JsonNode inspected = json.readTree(expect(docker.get("/containers/" + source.id() + "/json"), 200).body());

            int number = 1;
            for (Server server : same) number = Math.max(number, numberOf(server.name()) + 1);
            String name = project() + "-" + service + "-" + number;

            ObjectNode body = inspected.path("Config").deepCopy();
            // 호스트 이름은 비워야 새 컨테이너 ID를 따른다 (서버 구분에 쓴다)
            body.remove("Hostname");
            ((ObjectNode) body.path("Labels")).put(NUMBER_LABEL, Integer.toString(number));
            body.set("HostConfig", inspected.path("HostConfig").deepCopy());
            ObjectNode endpoints = json.createObjectNode();
            inspected.path("NetworkSettings").path("Networks").fieldNames().forEachRemaining(network ->
                    endpoints.putObject(network).putArray("Aliases").add(service).add(name));
            body.putObject("NetworkingConfig").set("EndpointsConfig", endpoints);

            String id = json.readTree(expect(docker.post("/containers/create?name=" + name, json.writeValueAsString(body)), 201).body())
                    .path("Id").asText();
            expect(docker.post("/containers/" + id + "/start"), 204);
            log.info("[A] 서버 생성 {} (관리자 memberId={})", name, adminId);
            return new Server(id, name, service, true, "Created", true, false);
        } catch (IOException e) {
            log.warn("[A] 서버 생성 실패 {}: {}", service, e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "서버를 만들지 못했어요.");
        }
    }

    /** 컨테이너를 지운다. 켜져 있으면 먼저 정상 종료시킨다. 요청만 받고 바로 돌아온다 */
    public void delete(String containerId, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        if (!docker.available()) throw new ResponseStatusException(HttpStatus.CONFLICT, "이 서버는 Docker에 연결되어 있지 않아요.");
        List<Server> servers;
        try {
            servers = servers();
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Docker에서 서버 목록을 읽지 못했어요.");
        }
        Server target = servers.stream().filter(server -> server.id().equals(containerId)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "서버를 찾을 수 없어요."));
        if (!target.controllable()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "콘솔에서 지울 수 없는 서버예요.");
        List<Server> same = servers.stream().filter(server -> server.service().equals(target.service())).toList();
        long running = same.stream().filter(Server::running).count();
        // 꺼진 마지막 한 대도 지우면 본뜰 컨테이너가 없어 콘솔에서 다시 만들 수 없다 (create)
        if (same.size() <= 1 || (target.running() && running <= 1)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "마지막 한 대는 지울 수 없어요.");
        }

        log.info("[A] 서버 삭제 {} (관리자 memberId={})", target.name(), adminId);
        Thread.ofVirtual().name("server-control").start(() -> {
            try {
                if (target.running()) docker.post("/containers/" + target.id() + "/stop?t=" + STOP_GRACE_SECONDS);
                // 이름 없는 볼륨만 함께 지운다. 업로드 폴더 같은 이름 있는 볼륨은 남는다
                DockerEngineClient.Response response = docker.delete("/containers/" + target.id() + "?v=1");
                if (response.status() >= 400) log.warn("[A] 서버 삭제 실패 {}: {}", target.name(), response.body());
            } catch (IOException | RuntimeException e) {
                log.warn("[A] 서버 삭제 응답 없음 {}: {}", target.name(), e.getMessage());
            }
        });
    }

    private static DockerEngineClient.Response expect(DockerEngineClient.Response response, int status) throws IOException {
        if (response.status() != status) throw new IOException("Docker 응답 " + response.status() + ": " + response.body());
        return response;
    }

    /** 'popcon-spring-3' → 3. 번호가 없으면 0 */
    private static int numberOf(String name) {
        try {
            return Integer.parseInt(name.substring(name.lastIndexOf('-') + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private List<Server> servers() throws IOException {
        String filters = URLEncoder.encode("{\"label\":[\"" + PROJECT_LABEL + "=" + project() + "\"]}", StandardCharsets.UTF_8);
        DockerEngineClient.Response response = docker.get("/containers/json?all=1&filters=" + filters);
        if (response.status() != 200) throw new IOException("Docker 응답 " + response.status());
        List<Server> servers = new ArrayList<>();
        for (JsonNode container : json.readTree(response.body())) {
            String id = container.path("Id").asText();
            String service = container.path("Labels").path(SERVICE_LABEL).asText("");
            String name = container.path("Names").path(0).asText(id).replaceFirst("^/", "");
            servers.add(new Server(id, name, service, "running".equals(container.path("State").asText()),
                    container.path("Status").asText(""), CONTROLLABLE.contains(service), id.startsWith(hostname)));
        }
        servers.sort(Comparator.comparing((Server server) -> !server.controllable())
                .thenComparing(Server::service).thenComparing(Server::name));
        return servers;
    }

    /** 이 서버가 속한 Compose 프로젝트 이름. 컨테이너의 호스트 이름은 컨테이너 ID 앞부분이다 */
    private String project() throws IOException {
        if (project != null) return project;
        DockerEngineClient.Response response = docker.get("/containers/" + hostname + "/json");
        if (response.status() != 200) throw new IOException("이 서버의 컨테이너를 찾지 못했습니다");
        String name = json.readTree(response.body()).path("Config").path("Labels").path(PROJECT_LABEL).asText("");
        if (name.isEmpty()) throw new IOException("Compose로 띄운 컨테이너가 아닙니다");
        project = name;
        return name;
    }

    private static String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
