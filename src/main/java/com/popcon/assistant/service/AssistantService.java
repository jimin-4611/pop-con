package com.popcon.assistant.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.assistant.ai.AssistantModel;
import com.popcon.assistant.ai.AssistantReply;
import com.popcon.assistant.ai.AssistantReply.Kind;
import com.popcon.assistant.domain.AssistantLink;
import com.popcon.common.constant.Policy;
import com.popcon.event.service.EventAiSearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * [S] AI 어시스턴트. 질문 하나를 Claude로 한 번 풀어 행사 찾기(SEARCH)면 목록을 찾고,
 * 이용 안내(HELP)면 사이트 안내서에 근거한 답과 이동 버튼을 돌려준다.
 * AI를 못 쓰면(키 없음, 호출 실패, 호출 제한 확인 실패) 질문 전체를 키워드로 넣어 행사를 찾는다.
 * 답은 Redis에 (날짜 + 대화 내용) 기준으로 캐시한다. 캐시가 없어도 동작은 같다.
 */
@Service
public class AssistantService {

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    /** 응답 스키마나 안내서가 바뀌면 버전을 올려 이전 캐시를 버린다 */
    private static final String CACHE_PREFIX = "assistant:reply:v2:";
    private static final String RATE_PREFIX = "assistant:rate:";
    private static final String GUEST_DAY_PREFIX = "assistant:guest-day:";
    private static final int ANSWER_MAX_LENGTH = 600;
    private static final int MAX_LINKS = 3;
    private static final String EMPTY_HELP_ANSWER =
            "저는 공연·전시·팝업 같은 행사를 찾아 드리고, 예매·취소·양도 같은 팝콘 이용 방법을 안내해 드려요. 궁금한 걸 물어봐 주세요.";

    private final AssistantModel model;
    private final EventAiSearchService searchService;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public AssistantService(AssistantModel model, EventAiSearchService searchService, StringRedisTemplate redis,
                            ObjectMapper objectMapper) {
        this.model = model;
        this.searchService = searchService;
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    /** 앞선 대화 한 마디. fromUser가 false면 어시스턴트가 한 답(검색 요약이나 안내 답)이다 */
    public record Turn(boolean fromUser, String text) {
    }

    /**
     * kind별로 채워지는 값: SEARCH는 search, HELP는 answer·links. OFF_TOPIC은 모두 비어 있다.
     * search.aiApplied()가 false면 AI 없이 질문 전체를 키워드로 찾은 결과다
     */
    public record Answer(Kind kind, String answer, List<AssistantLink> links, EventAiSearchService.Result search) {

        static Answer offTopic() {
            return new Answer(Kind.OFF_TOPIC, null, List.of(), null);
        }

        /** 승인된 관계자가 아니면 관계자 전용 이동 버튼을 뺀다 (상단 메뉴와 같은 기준) */
        public Answer visibleTo(boolean partner) {
            if (partner) {
                return this;
            }
            return new Answer(kind, answer, links.stream().filter(link -> !link.isPartnerOnly()).toList(), search);
        }
    }

    public static class TooManyRequestsException extends RuntimeException {
        public TooManyRequestsException(String message) {
            super(message);
        }
    }

    /**
     * @param memberId 로그인 회원 (비회원이면 null). 호출 제한 단위다
     * @param clientIp 비회원 호출 제한 단위
     * @param question 이번 질문 (비어 있지 않고 Policy.ASSISTANT_MAX_QUESTION_LENGTH 이하)
     * @param history  앞선 대화 (오래된 것부터, 길이는 부르는 쪽이 줄여 둔다)
     */
    public Answer ask(Long memberId, String clientIp, String question, List<Turn> history, int page, int size) {
        if (!hasWord(question)) {
            return Answer.offTopic();
        }
        LocalDate today = searchService.today();
        Optional<AssistantReply> reply = findReply(memberId, clientIp, conversation(history, question), today);
        if (reply.isEmpty()) {
            return new Answer(Kind.SEARCH, null, List.of(), searchService.search(null, question, page, size));
        }
        return switch (Kind.parse(reply.get().kind())) {
            case SEARCH -> new Answer(Kind.SEARCH, null, List.of(), searchService.search(reply.get().search(), question, page, size));
            case HELP -> help(reply.get());
            case OFF_TOPIC -> Answer.offTopic();
        };
    }

    private static Answer help(AssistantReply reply) {
        String answer = reply.answer() == null ? "" : reply.answer().strip();
        if (answer.isEmpty()) {
            answer = EMPTY_HELP_ANSWER;
        } else if (answer.length() > ANSWER_MAX_LENGTH) {
            answer = answer.substring(0, ANSWER_MAX_LENGTH);
        }
        List<AssistantLink> links = reply.links() == null ? List.of() : reply.links().stream()
                .map(AssistantLink::fromKey)
                .flatMap(Optional::stream)
                .distinct()
                .limit(MAX_LINKS)
                .toList();
        return new Answer(Kind.HELP, answer, links, null);
    }

    /** 모델에게 보내는 글. 캐시 키도 이 글로 만든다 */
    static String conversation(List<Turn> history, String question) {
        if (history.isEmpty()) {
            return question;
        }
        String earlier = history.stream()
                .map(turn -> (turn.fromUser() ? "사용자: " : "팝콘: ") + turn.text().strip())
                .collect(Collectors.joining("\n"));
        return "[앞선 대화]\n" + earlier + "\n\n[이번 질문]\n" + question;
    }

    /** "ㅋㅋㅋ", "?!"처럼 낱자·기호뿐인 입력은 모델을 부르지 않고 걸러 낸다 */
    private static boolean hasWord(String question) {
        return question.codePoints().anyMatch(cp -> {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(cp);
            return Character.isLetterOrDigit(cp)
                    && block != Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
                    && block != Character.UnicodeBlock.HANGUL_JAMO;
        });
    }

    private Optional<AssistantReply> findReply(Long memberId, String clientIp, String conversation, LocalDate today) {
        if (!model.isEnabled()) {
            return Optional.empty();
        }
        String cacheKey = CACHE_PREFIX + today + ":" + sha256(conversation.toLowerCase());
        Optional<AssistantReply> cached = readCache(cacheKey);
        if (cached.isPresent()) {
            return cached;
        }
        if (!checkRate(memberId, clientIp, today)) {
            // 호출 제한을 확인할 수 없으면(Redis 장애) 비용이 드는 모델을 부르지 않고 일반 키워드 검색으로 처리한다
            return Optional.empty();
        }
        Optional<AssistantReply> reply = model.reply(conversation, today, searchService.sidoChoices(today));
        reply.ifPresent(r -> writeCache(cacheKey, r));
        return reply;
    }

    /**
     * 회원은 회원별, 비회원은 IP별로 분당 호출 수를 센다. 비회원은 IP별 하루 호출 수도 센다.
     * @return 모델을 불러도 되면 true. 확인 자체가 실패하면(Redis 장애) false: 제한 없이 유료 API를 부르지 않게
     */
    private boolean checkRate(Long memberId, String clientIp, LocalDate today) {
        String who = memberId != null ? "member:" + memberId : "ip:" + clientIp;
        Long perMinute;
        Long perDay = null;
        try {
            perMinute = increment(RATE_PREFIX + who + ":" + (System.currentTimeMillis() / 60_000), Duration.ofMinutes(2));
            if (memberId == null) {
                perDay = increment(GUEST_DAY_PREFIX + clientIp + ":" + today, Duration.ofDays(2));
            }
        } catch (RuntimeException e) {
            log.warn("[S] AI 어시스턴트: 호출 제한 확인 실패 (Redis) - 일반 검색으로 처리 {}", e.toString());
            return false;
        }
        if (perMinute == null || (memberId == null && perDay == null)) {
            return false;
        }
        if (perMinute > Policy.ASSISTANT_PER_MINUTE) {
            throw new TooManyRequestsException("질문이 너무 많아요. 잠시 후 다시 물어봐 주세요.");
        }
        if (memberId == null && perDay > Policy.ASSISTANT_GUEST_PER_DAY) {
            throw new TooManyRequestsException("오늘 비회원으로 물어볼 수 있는 횟수를 다 썼어요. 로그인하면 계속 물어볼 수 있어요.");
        }
        return true;
    }

    private Long increment(String key, Duration ttl) {
        Long count = redis.opsForValue().increment(key);
        if (Objects.equals(count, 1L)) {
            redis.expire(key, ttl);
        }
        return count;
    }

    private Optional<AssistantReply> readCache(String key) {
        try {
            String json = redis.opsForValue().get(key);
            return json == null ? Optional.empty() : Optional.of(objectMapper.readValue(json, AssistantReply.class));
        } catch (RuntimeException | JsonProcessingException e) {
            return Optional.empty();
        }
    }

    private void writeCache(String key, AssistantReply reply) {
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(reply), Duration.ofHours(Policy.ASSISTANT_CACHE_HOURS));
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("[S] AI 어시스턴트: 캐시 저장 실패 - {}", e.toString());
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
