package com.popcon.systemstatus.service;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.popcon.systemstatus.dto.SystemStatus;
import com.popcon.systemstatus.dto.SystemStatus.Instance;
import com.popcon.systemstatus.dto.SystemStatus.Link;
import com.popcon.systemstatus.dto.SystemStatus.Node;
import com.popcon.systemstatus.dto.SystemStatus.State;
import com.popcon.systemstatus.mapper.SystemStatusMapper;
import com.popcon.ticketing.config.PaymentMessagingConfig;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Service;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * [A] 구성 요소마다 실제로 한 번 불러 보고 상태를 정한다. 메인 앱이 직접 닿을 수 있는 것만 확인한다.
 * 결제 서버·PG·외부 서비스는 주소에 연결이 되는지만 본다 (인증까지 되는지는 보지 않는다).
 */
@Service
public class SystemStatusService {
    /** 한 번 확인한 결과를 이만큼 다시 쓴다. 관리자 여러 명이 열어도 확인은 한 번만 나간다 */
    static final long INTERNAL_CACHE_MS = 2_000;
    /** 외부 서비스는 자주 두드리지 않는다 */
    static final long EXTERNAL_CACHE_MS = 30_000;
    /** 확인 하나가 이보다 오래 걸리면 응답 없음으로 본다 */
    static final int CHECK_TIMEOUT_MS = 3_000;
    /** 이보다 느리면 지연 */
    static final long INTERNAL_SLOW_MS = 300;
    static final long EXTERNAL_SLOW_MS = 1_500;

    private static final String CLUSTER_ONLY = "이 서버 프로필에서는 쓰지 않아요 (cluster 프로필 필요)";

    private final SystemStatusMapper mapper;
    private final InstanceReporter instances;
    private final TrafficCounter redisTraffic;
    private final RedisConnectionFactory redis;
    private final ObjectProvider<ElasticsearchClient> elasticsearch;
    private final ObjectProvider<ConnectionFactory> rabbit;
    private final ObjectProvider<ClientRegistrationRepository> socialLogins;
    private final boolean cluster;
    private final String paymentUrl;
    private final String mockPgUrl;
    private final String tossUrl;
    private final String aiKey;
    private final String aiUrl;
    private final String mailUser;
    private final String mailHost;
    private final int mailPort;

    private final ExecutorService checks = Executors.newVirtualThreadPerTaskExecutor();
    private final Object lock = new Object();
    private volatile SystemStatus cached;
    private volatile Map<String, Node> externalCached = Map.of();
    private long externalCheckedAt;
    /** Redis가 지금까지 처리한 명령 수. 확인에 실패하면 null */
    private volatile Long redisCommandTotal;

    public SystemStatusService(SystemStatusMapper mapper, InstanceReporter instances, RedisConnectionFactory redis,
                               TrafficCounter traffic,
                               ObjectProvider<ElasticsearchClient> elasticsearch,
                               ObjectProvider<ConnectionFactory> rabbit,
                               ObjectProvider<ClientRegistrationRepository> socialLogins,
                               Environment environment,
                               @Value("${popcon.payment.base-url:}") String paymentUrl,
                               @Value("${popcon.system-status.mock-pg-url:http://mock-pg:8082}") String mockPgUrl,
                               @Value("${popcon.system-status.toss-url:https://api.tosspayments.com}") String tossUrl,
                               @Value("${popcon.ai.api-key:}") String aiKey,
                               @Value("${popcon.system-status.ai-url:https://api.anthropic.com}") String aiUrl,
                               @Value("${spring.mail.username:}") String mailUser,
                               @Value("${spring.mail.host:}") String mailHost,
                               @Value("${spring.mail.port:587}") int mailPort) {
        this.mapper = mapper;
        this.instances = instances;
        this.redisTraffic = traffic;
        this.redis = redis;
        this.elasticsearch = elasticsearch;
        this.rabbit = rabbit;
        this.socialLogins = socialLogins;
        this.cluster = environment.acceptsProfiles(Profiles.of("cluster"));
        this.paymentUrl = paymentUrl;
        this.mockPgUrl = mockPgUrl;
        this.tossUrl = tossUrl;
        this.aiKey = aiKey;
        this.aiUrl = aiUrl;
        this.mailUser = mailUser;
        this.mailHost = mailHost;
        this.mailPort = mailPort;
    }

    public SystemStatus status() {
        SystemStatus seen = cached;
        long now = System.currentTimeMillis();
        if (seen != null && now - seen.checkedAt() < INTERNAL_CACHE_MS) return seen;
        synchronized (lock) {
            now = System.currentTimeMillis();
            if (cached != null && now - cached.checkedAt() < INTERNAL_CACHE_MS) return cached;
            cached = check(now);
            return cached;
        }
    }

    private SystemStatus check(long now) {
        Map<String, Supplier<Node>> internal = new LinkedHashMap<>();
        redisCommandTotal = null;
        internal.put("mysql", this::mysql);
        internal.put("redis", this::redis);
        internal.put("es", this::elasticsearch);
        internal.put("rabbitmq", this::rabbitmq);
        internal.put("payment", () -> cluster && !paymentUrl.isBlank()
                ? reach("payment", paymentUrl, INTERNAL_SLOW_MS) : off("payment", CLUSTER_ONLY));

        Map<String, Node> found = new LinkedHashMap<>();
        found.put("spring", null);
        found.putAll(runAll(internal));
        found.putAll(external(now));
        // Redis가 응답하지 않으면 다른 서버의 보고를 읽으려고 기다리지 않는다
        List<Instance> servers = found.get("redis").state() == State.DOWN ? List.of(instances.mine()) : instances.all(now);
        long alive = servers.stream().filter(server -> server.state() == State.UP).count();
        found.put("spring", new Node("spring", State.UP, null,
                servers.size() > 1 ? "서버 " + servers.size() + "대 중 " + alive + "대 보고 중" : "이 응답을 만든 서버"));
        // DB가 응답하지 않을 때 건수 조회까지 기다리지 않는다
        boolean database = found.get("mysql").state() != State.DOWN;
        return new SystemStatus(now, List.copyOf(found.values()), links(now, database, servers), servers);
    }

    /**
     * 외부 서비스는 가끔만 확인한다. 처음 한 번만 기다리고, 그 뒤로는 지난 결과를 바로 주면서 뒤에서 다시 확인한다
     * (끊긴 주소는 답이 올 때까지 몇 초씩 걸려서, 기다리면 상태 화면 전체가 느려진다)
     */
    private Map<String, Node> external(long now) {
        if (now - externalCheckedAt < EXTERNAL_CACHE_MS) return externalCached;
        externalCheckedAt = now;
        Map<String, Supplier<Node>> tasks = new LinkedHashMap<>();
        tasks.put("mockpg", () -> cluster ? reach("mockpg", mockPgUrl, INTERNAL_SLOW_MS) : off("mockpg", CLUSTER_ONLY));
        tasks.put("toss", () -> cluster ? reach("toss", tossUrl, EXTERNAL_SLOW_MS) : off("toss", CLUSTER_ONLY));
        tasks.put("social", this::social);
        tasks.put("ai", () -> aiKey.isBlank()
                ? off("ai", "API 키가 비어 있어 키워드 검색으로 동작해요") : reach("ai", aiUrl, EXTERNAL_SLOW_MS));
        tasks.put("smtp", this::smtp);
        if (externalCached.isEmpty()) {
            externalCached = runAll(tasks);
        } else {
            checks.submit(() -> { externalCached = runAll(tasks); });
        }
        return externalCached;
    }

    /** 확인을 한꺼번에 내보내고, 제한 시간 안에 못 끝낸 것은 응답 없음으로 둔다 */
    private Map<String, Node> runAll(Map<String, Supplier<Node>> tasks) {
        Map<String, Future<Node>> running = new LinkedHashMap<>();
        tasks.forEach((id, task) -> running.put(id, checks.submit((Callable<Node>) task::get)));
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CHECK_TIMEOUT_MS);
        Map<String, Node> done = new LinkedHashMap<>();
        running.forEach((id, future) -> {
            try {
                done.put(id, future.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            } catch (Exception e) {
                future.cancel(true);
                done.put(id, down(id, CHECK_TIMEOUT_MS / 1000 + "초 안에 응답이 없어요"));
            }
        });
        return done;
    }

    private Node mysql() {
        return timed("mysql", INTERNAL_SLOW_MS, () -> {
            mapper.ping();
            return "SELECT 1";
        });
    }

    private Node redis() {
        return timed("redis", INTERNAL_SLOW_MS, () -> {
            try (RedisConnection connection = redis.getConnection()) {
                connection.ping();
                Properties stats = connection.serverCommands().info("stats");
                String total = stats == null ? null : stats.getProperty("total_commands_processed");
                redisCommandTotal = total == null ? null : Long.parseLong(total.trim());
            }
            return "PING";
        });
    }

    private Node elasticsearch() {
        ElasticsearchClient client = elasticsearch.getIfAvailable();
        if (client == null) return off("es", "검색 엔진 연결이 설정되지 않았어요");
        return timed("es", INTERNAL_SLOW_MS, () -> {
            if (!client.ping().value()) throw new IllegalStateException("ping 실패");
            return "ping";
        });
    }

    private Node rabbitmq() {
        ConnectionFactory factory = rabbit.getIfAvailable();
        if (!cluster || factory == null) return off("rabbitmq", CLUSTER_ONLY);
        return timed("rabbitmq", INTERNAL_SLOW_MS, () -> {
            QueueInformation queue = new RabbitAdmin(factory).getQueueInfo(PaymentMessagingConfig.RESULT_QUEUE);
            String waiting = queue == null ? "결제 결과 큐가 아직 없어요"
                    : "결제 결과 큐 대기 " + queue.getMessageCount() + "건 · 소비자 " + queue.getConsumerCount();
            return waiting + pendingOutbox();
        });
    }

    private String pendingOutbox() {
        try {
            return " · 발행 못 한 결과 " + mapper.countPendingOutbox() + "건";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private Node social() {
        ClientRegistrationRepository repository = socialLogins.getIfAvailable();
        List<ClientRegistration> registered = new ArrayList<>();
        if (repository instanceof Iterable<?> all) {
            for (Object one : all) if (one instanceof ClientRegistration registration) registered.add(registration);
        }
        if (registered.isEmpty()) return off("social", "등록된 소셜 로그인이 없어요 (버튼은 \"준비 중\")");
        Node worst = null;
        List<String> names = new ArrayList<>();
        for (ClientRegistration registration : registered) {
            Node one = reach("social", registration.getProviderDetails().getTokenUri(), EXTERNAL_SLOW_MS);
            names.add(registration.getClientName() + (one.state() == State.DOWN ? " 연결 안 됨" : ""));
            if (worst == null || one.state().ordinal() > worst.state().ordinal()
                    || (one.state() == worst.state() && one.latencyMs() != null
                    && (worst.latencyMs() == null || one.latencyMs() > worst.latencyMs()))) worst = one;
        }
        return new Node("social", worst.state(), worst.latencyMs(), String.join(", ", names) + " · 연결만 확인");
    }

    private Node smtp() {
        if (mailUser.isBlank()) return off("smtp", "메일 계정이 비어 있어 발송 대신 로그만 남겨요");
        Node reached = reach("smtp", "smtp://" + mailHost + ":" + mailPort, EXTERNAL_SLOW_MS);
        String waiting;
        try {
            waiting = " · 발송 대기 " + mapper.countPendingMails() + "건";
        } catch (RuntimeException e) {
            waiting = "";
        }
        return new Node("smtp", reached.state(), reached.latencyMs(), reached.detail() + waiting);
    }

    /** 주소의 호스트·포트에 연결이 되는지만 본다 */
    private Node reach(String id, String url, long slowMs) {
        URI target = URI.create(url.trim());
        int port = target.getPort() > 0 ? target.getPort() : "https".equals(target.getScheme()) ? 443 : 80;
        return timed(id, slowMs, () -> {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(target.getHost(), port), CHECK_TIMEOUT_MS);
            }
            return target.getHost() + ":" + port + " 연결만 확인";
        });
    }

    private Node timed(String id, long slowMs, Callable<String> check) {
        long started = System.nanoTime();
        try {
            String detail = check.call();
            long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            return new Node(id, took > slowMs ? State.SLOW : State.UP, took, detail);
        } catch (Exception e) {
            return down(id, reason(e));
        }
    }

    private static String reason(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        return root.getClass().getSimpleName() + (message == null ? "" : ": " + message.lines().findFirst().orElse(""));
    }

    private static Node down(String id, String detail) {
        return new Node(id, State.DOWN, null, detail);
    }

    private static Node off(String id, String detail) {
        return new Node(id, State.OFF, null, detail);
    }

    /** 연결별 최근 1분 처리량. 잴 방법이 없는 연결은 null로 둔다 */
    private List<Link> links(long now, boolean database, List<Instance> servers) {
        LocalDateTime since = LocalDateTime.now().minusNanos(TimeUnit.MILLISECONDS.toNanos(TrafficCounter.WINDOW_MS));
        Long requested = cluster && database ? count(() -> mapper.countPaymentsRequestedSince(since)) : null;
        Long settled = cluster && database ? count(() -> mapper.countPaymentsSettledSince(since)) : null;
        List<Link> links = new ArrayList<>();
        links.add(new Link("b-s", servers.stream().mapToLong(Instance::requestsPerMinute).sum(), "요청"));
        links.add(new Link("s-db", servers.stream().mapToLong(Instance::queriesPerMinute).sum(), "쿼리(MyBatis)"));
        Long commands = redisCommandTotal;
        links.add(new Link("s-r", commands == null ? null : redisTraffic.perMinute("redis", commands, now), "명령(Redis 전체)"));
        links.add(new Link("s-es", null, null));
        links.add(new Link("s-so", null, null));
        links.add(new Link("s-ai", null, null));
        links.add(new Link("s-sm", mailUser.isBlank() || !database ? null : count(() -> mapper.countMailsSentSince(since)), "메일"));
        links.add(new Link("s-p", requested, "결제 요청"));
        links.add(new Link("p-db", requested, "결제 요청"));
        // 어느 PG로 갔는지는 결제 서버만 안다 (popcon.pg.provider)
        links.add(new Link("p-pg", null, null));
        links.add(new Link("p-ts", null, null));
        links.add(new Link("p-mq", settled, "결제 결과"));
        links.add(new Link("mq-s", settled, "결제 결과"));
        return links;
    }

    /** 테이블이 없는 DB(결제 테이블 미적용)에서는 값 없음 */
    private static Long count(Supplier<Long> query) {
        try {
            return query.get();
        } catch (RuntimeException e) {
            return null;
        }
    }
}
