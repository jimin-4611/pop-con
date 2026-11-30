package com.popcon.event.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.ai.SearchIntent;
import com.popcon.event.ai.SearchIntentParser;
import com.popcon.event.domain.Category;
import com.popcon.event.domain.Region;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.mapper.RegionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * [S] 자연어 검색. 질문을 Claude로 검색 조건으로 바꾼 뒤 기존 목록 검색(EventService.search)을 그대로 쓴다.
 * 모델이 준 값은 전부 허용 목록·형식으로 다시 검증한다. AI를 못 쓰면 질문 전체를 키워드로 넣어 검색한다.
 * 해석 결과는 Redis에 (날짜 + 질문) 기준으로 캐시한다. 캐시가 없어도 동작은 같다.
 */
@Service
public class EventAiSearchService {

    private static final Logger log = LoggerFactory.getLogger(EventAiSearchService.class);
    private static final int KEYWORD_MAX_LENGTH = 50;
    private static final int REGION_TEXT_MAX_LENGTH = 20;
    /** 해석 스키마가 바뀌면 버전을 올려 이전 캐시를 버린다 */
    private static final String CACHE_PREFIX = "ai-search:intent:v4:";
    private static final String RATE_PREFIX = "ai-search:rate:";

    private final SearchIntentParser parser;
    private final EventService eventService;
    private final RegionMapper regionMapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public EventAiSearchService(SearchIntentParser parser, EventService eventService, RegionMapper regionMapper,
                                StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.parser = parser;
        this.eventService = eventService;
        this.regionMapper = regionMapper;
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    /**
     * 화면에 보여 줄 해석 결과. 코드 값(sidoCode, sigunguCode, region)은 화면이 조건 칩을 뺄 때
     * /api/events 로 다시 검색하는 데 쓴다. region은 지역 코드가 없는 지역의 주소 검색어다
     */
    public record Filters(String category, String categoryLabel, String keyword,
                          String sidoCode, String sidoName, String sigunguCode, String sigunguName, String region,
                          LocalDate dateFrom, LocalDate dateTo, Integer maxPrice, String sort) {

        static Filters of(EventSearchCondition c, String sidoName, String sigunguName) {
            Category category = c.getCategory();
            return new Filters(category == null ? null : category.name(), category == null ? null : category.getLabel(),
                    c.getKeyword(), c.getSidoCode(), sidoName, c.getSigunguCode(), sigunguName, c.getAddressKeyword(),
                    c.getDateFrom(), c.getDateTo(), c.getMaxPrice(), c.getSort().name());
        }
    }

    /**
     * offTopic: 행사 검색이 아닌 질문이라 검색하지 않았다 (aiApplied=false, 결과 0건).
     * notice: 조건을 그대로 적용하지 못했을 때 사용자에게 알릴 말 (없으면 null)
     */
    public record Result(boolean aiApplied, boolean offTopic, String summary, String notice, Filters filters,
                         PageResponse<EventCard> page, EventSearchCondition condition) {

        static Result ofOffTopic(EventSearchCondition condition) {
            return new Result(false, true, null, null, Filters.of(condition, null, null),
                    new PageResponse<>(List.of(), 0, condition), condition);
        }
    }

    public static class TooManyRequestsException extends RuntimeException {
    }

    /**
     * @param query     사용자가 쓴 질문 (비어 있지 않고 Policy.AI_SEARCH_MAX_QUERY_LENGTH 이하)
     * @param previousQuery 대화 검색의 직전 질문 (없으면 null)
     * @param clientKey 호출 제한 단위 (IP)
     */
    public Result search(String query, String previousQuery, String clientKey, int page, int size) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setPage(page);
        condition.setSize(size);
        condition.setSort(EventSearchCondition.Sort.POPULAR);
        if (!hasWord(query)) {
            return Result.ofOffTopic(condition);
        }

        LocalDate today = eventService.today();
        // 진행 중 행사가 있는 시·도만 모델에 준다 (광주광역시처럼 통합 전 코드에 행사가 없는 경우를 피한다).
        // 행사 전체를 묶어 세는 쿼리라, 모델을 부르거나 해석 결과에 시·도가 있을 때만 한 번 읽는다 (캐시 적중·AI 꺼짐이면 안 읽음)
        Supplier<List<Region>> sidoList = memoize(() -> regionMapper.findSidoWithEventCount(today).stream().map(rc -> {
            Region region = new Region();
            region.setRegionCode(rc.getRegionCode());
            region.setName(rc.getName());
            return region;
        }).toList());
        Optional<SearchIntent> intent = findIntent(query, previousQuery, clientKey, today, sidoList);

        if (intent.isEmpty()) {
            condition.setKeyword(truncate(query, KEYWORD_MAX_LENGTH));
            Filters filters = Filters.of(condition, null, null);
            return new Result(false, false, null, null, filters, eventService.search(condition), condition);
        }
        if (intent.get().offTopic()) {
            return Result.ofOffTopic(condition);
        }

        Filters filters = apply(intent.get(), condition, today, sidoList);
        PageResponse<EventCard> found = eventService.search(condition);
        String notice = null;
        if (found.getTotalCount() == 0 && condition.getMaxPrice() != null) {
            // 수집 행사는 가격 정보(min_price)가 비어 있는 경우가 많다. 가격 조건 때문에 0건이면 빼고 다시 찾는다
            condition.setMaxPrice(null);
            found = eventService.search(condition);
            if (found.getTotalCount() > 0) {
                notice = "가격 정보가 등록된 행사가 없어 가격 조건은 빼고 찾았어요.";
                filters = Filters.of(condition, filters.sidoName(), filters.sigunguName());
            }
        }
        return new Result(true, false, truncate(intent.get().summary(), 100), notice, filters, found, condition);
    }

    /** "ㅋㅋㅋ", "?!"처럼 낱자·기호뿐인 입력은 모델을 부르지 않고 걸러 낸다 */
    private static boolean hasWord(String query) {
        return query.codePoints().anyMatch(cp -> {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(cp);
            return Character.isLetterOrDigit(cp)
                    && block != Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO
                    && block != Character.UnicodeBlock.HANGUL_JAMO;
        });
    }

    private Optional<SearchIntent> findIntent(String query, String previousQuery, String clientKey, LocalDate today,
                                              Supplier<List<Region>> sidoList) {
        if (!parser.isEnabled()) {
            return Optional.empty();
        }
        String cacheKey = CACHE_PREFIX + today + ":" + sha256((previousQuery == null ? "" : previousQuery.toLowerCase() + "\n") + query.toLowerCase());
        Optional<SearchIntent> cached = readCache(cacheKey);
        if (cached.isPresent()) {
            return cached;
        }
        if (!checkRate(clientKey)) {
            // 호출 제한을 확인할 수 없으면(Redis 장애) 비용이 드는 모델을 부르지 않고 일반 키워드 검색으로 처리한다
            return Optional.empty();
        }
        Optional<SearchIntent> parsed = parser.parse(query, previousQuery, today, sidoList.get());
        parsed.ifPresent(intent -> writeCache(cacheKey, intent));
        return parsed;
    }

    /** 모델 출력 → 검색 조건. 형식이 틀리거나 목록에 없는 값은 버린다 */
    private Filters apply(SearchIntent intent, EventSearchCondition condition, LocalDate today,
                          Supplier<List<Region>> sidoList) {
        Category category = Category.fromParam(intent.category());
        condition.setCategory(category);
        condition.setKeyword(truncate(intent.keyword(), KEYWORD_MAX_LENGTH));

        Region sido = intent.sidoCode() == null ? null : sidoList.get().stream()
                .filter(r -> r.getRegionCode().equals(intent.sidoCode()))
                .findFirst().orElse(null);
        String sigunguName = null;
        if (sido != null) {
            condition.setSidoCode(sido.getRegionCode());
            String name = intent.sigunguName() == null ? "" : intent.sigunguName().trim();
            String sigunguCode = name.isEmpty() ? null
                    : regionMapper.findSigunguCodeByName(sido.getRegionCode(), name);
            if (sigunguCode != null) {
                condition.setSigunguCode(sigunguCode);
                sigunguName = name;
            } else if (!name.isEmpty()) {
                // region 테이블에 없는 시·군·구는 장소 주소로 찾는다
                condition.setAddressKeyword(truncate(name, REGION_TEXT_MAX_LENGTH));
                sigunguName = condition.getAddressKeyword();
            }
        }
        String regionText = null;
        if (sido == null) {
            // region 테이블에 없는 시·도(부산 등)와 해외 지역은 장소 주소로 찾는다
            condition.setAddressKeyword(truncate(intent.regionText(), REGION_TEXT_MAX_LENGTH));
            regionText = condition.getAddressKeyword();
        }

        LocalDate from = parseDate(intent.dateFrom());
        LocalDate to = parseDate(intent.dateTo());
        if (from != null && to != null && to.isBefore(from)) {
            to = from;
        }
        if (to != null && to.isBefore(today)) {
            from = null;
            to = null;
        }
        condition.setDateFrom(from);
        condition.setDateTo(to);

        condition.setMaxPrice(intent.maxPrice() >= 0 ? intent.maxPrice() : null);
        condition.setSort(parseSort(intent.sort()));

        return Filters.of(condition, sido == null ? regionText : sido.getName(), sigunguName);
    }

    /** @return 모델을 불러도 되면 true. 확인 자체가 실패하면(Redis 장애) false: 제한 없이 유료 API를 부르지 않게 */
    private boolean checkRate(String clientKey) {
        Long count;
        try {
            String key = RATE_PREFIX + clientKey + ":" + (System.currentTimeMillis() / 60_000);
            count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofMinutes(2));
            }
        } catch (RuntimeException e) {
            log.warn("[S] 자연어 검색: 호출 제한 확인 실패 (Redis) - 일반 검색으로 처리 {}", e.toString());
            return false;
        }
        if (count == null) return false;
        if (count > Policy.AI_SEARCH_PER_MINUTE) {
            throw new TooManyRequestsException();
        }
        return true;
    }

    /** 처음 get() 때 한 번만 읽는다 (요청 하나 안에서만 쓰므로 동기화하지 않는다) */
    private static <T> Supplier<T> memoize(Supplier<T> loader) {
        return new Supplier<>() {
            private T value;
            private boolean loaded;

            @Override
            public T get() {
                if (!loaded) {
                    value = loader.get();
                    loaded = true;
                }
                return value;
            }
        };
    }

    private Optional<SearchIntent> readCache(String key) {
        try {
            String json = redis.opsForValue().get(key);
            return json == null ? Optional.empty() : Optional.of(objectMapper.readValue(json, SearchIntent.class));
        } catch (RuntimeException | JsonProcessingException e) {
            return Optional.empty();
        }
    }

    private void writeCache(String key, SearchIntent intent) {
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(intent),
                    Duration.ofHours(Policy.AI_SEARCH_CACHE_HOURS));
        } catch (RuntimeException | JsonProcessingException e) {
            log.warn("[S] 자연어 검색: 캐시 저장 실패 - {}", e.toString());
        }
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static EventSearchCondition.Sort parseSort(String value) {
        try {
            return EventSearchCondition.Sort.valueOf(value == null ? "" : value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return EventSearchCondition.Sort.POPULAR;
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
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
