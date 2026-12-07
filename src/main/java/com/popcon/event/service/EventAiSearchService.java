package com.popcon.event.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.ai.SearchIntent;
import com.popcon.event.domain.Category;
import com.popcon.event.domain.Region;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.mapper.RegionMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * [S] AI가 푼 검색 조건으로 행사를 찾는다. 기존 목록 검색(EventService.search)을 그대로 쓴다.
 * 모델이 준 값은 전부 허용 목록·형식으로 다시 검증한다. 조건이 없으면(AI를 못 쓰면) 질문 전체를 키워드로 넣어 찾는다.
 * 모델 호출·호출 제한·캐시는 AI 어시스턴트(AssistantService)가 맡는다.
 */
@Service
public class EventAiSearchService {

    private static final int KEYWORD_MAX_LENGTH = 50;
    private static final int REGION_TEXT_MAX_LENGTH = 20;

    private final EventService eventService;
    private final RegionMapper regionMapper;

    public EventAiSearchService(EventService eventService, RegionMapper regionMapper) {
        this.eventService = eventService;
        this.regionMapper = regionMapper;
    }

    /**
     * 화면에 보여 줄 해석 결과. 코드 값(sidoCode, sigunguCode, region)은 화면이 조건 칩을 뺄 때
     * /api/events 로 다시 검색하는 데 쓴다. region은 지역 코드가 없는 지역의 주소 검색어다
     */
    public record Filters(String category, String categoryLabel, String keyword, String tag,
                          String sidoCode, String sidoName, String sigunguCode, String sigunguName, String region,
                          LocalDate dateFrom, LocalDate dateTo, Integer maxPrice, String sort) {

        static Filters of(EventSearchCondition c, String sidoName, String sigunguName) {
            Category category = c.getCategory();
            return new Filters(category == null ? null : category.name(), category == null ? null : category.getLabel(),
                    c.getKeyword(), c.getTag(), c.getSidoCode(), sidoName, c.getSigunguCode(), sigunguName, c.getAddressKeyword(),
                    c.getDateFrom(), c.getDateTo(), c.getMaxPrice(), c.getSort().name());
        }
    }

    /** aiApplied=false면 AI 조건 없이 질문 전체를 키워드로 찾은 결과. notice: 조건을 그대로 적용하지 못했을 때 알릴 말 */
    public record Result(boolean aiApplied, String summary, String notice, Filters filters,
                         PageResponse<EventCard> page, EventSearchCondition condition) {
    }

    public LocalDate today() {
        return eventService.today();
    }

    /**
     * 모델에게 알려 줄 시·도 목록. 진행 중 행사가 있는 시·도만 준다 (광주광역시처럼 통합 전 코드에 행사가 없는 경우를 피한다).
     * 행사 전체를 묶어 세는 쿼리라, 모델을 부르거나 해석 결과에 시·도가 있을 때만 읽는다
     */
    public List<Region> sidoChoices(LocalDate today) {
        return regionMapper.findSidoWithEventCount(today).stream().map(rc -> {
            Region region = new Region();
            region.setRegionCode(rc.getRegionCode());
            region.setName(rc.getName());
            return region;
        }).toList();
    }

    /**
     * @param intent AI가 푼 조건. null이면 질문 전체를 키워드로 찾는다
     * @param query  사용자가 쓴 질문
     */
    public Result search(SearchIntent intent, String query, int page, int size) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setPage(page);
        condition.setSize(size);
        condition.setSort(EventSearchCondition.Sort.POPULAR);

        if (intent == null) {
            condition.setKeyword(truncate(query, KEYWORD_MAX_LENGTH));
            return new Result(false, null, null, Filters.of(condition, null, null), eventService.search(condition), condition);
        }

        Filters filters = apply(intent, condition, eventService.today());
        PageResponse<EventCard> found = eventService.search(condition);
        String notice = null;
        if (found.getTotalCount() == 0 && condition.getTag() != null) {
            // 태그는 모델이 짐작한 말이라 관계자가 붙인 태그와 어긋날 수 있다. 태그 때문에 0건이면 빼고 다시 찾는다
            String tag = condition.getTag();
            condition.setTag(null);
            PageResponse<EventCard> withoutTag = eventService.search(condition);
            if (withoutTag.getTotalCount() > 0) {
                found = withoutTag;
                notice = "'#" + tag + "' 태그가 붙은 행사가 없어 태그 조건은 빼고 찾았어요.";
                filters = Filters.of(condition, filters.sidoName(), filters.sigunguName());
            } else {
                condition.setTag(tag);
            }
        }
        if (found.getTotalCount() == 0 && condition.getMaxPrice() != null) {
            // 수집 행사는 가격 정보(min_price)가 비어 있는 경우가 많다. 가격 조건 때문에 0건이면 빼고 다시 찾는다
            condition.setMaxPrice(null);
            found = eventService.search(condition);
            if (found.getTotalCount() > 0) {
                notice = "가격 정보가 등록된 행사가 없어 가격 조건은 빼고 찾았어요.";
                filters = Filters.of(condition, filters.sidoName(), filters.sigunguName());
            }
        }
        return new Result(true, truncate(intent.summary(), 100), notice, filters, found, condition);
    }

    /** 모델 출력 → 검색 조건. 형식이 틀리거나 목록에 없는 값은 버린다 */
    private Filters apply(SearchIntent intent, EventSearchCondition condition, LocalDate today) {
        Category category = Category.fromParam(intent.category());
        condition.setCategory(category);
        condition.setKeyword(truncate(intent.keyword(), KEYWORD_MAX_LENGTH));
        condition.setTag(truncate(intent.tag(), Policy.EVENT_TAG_MAX_LENGTH));

        String sidoCode = intent.sidoCode() == null ? "" : intent.sidoCode().trim();
        Region sido = sidoCode.isEmpty() ? null : sidoChoices(today).stream()
                .filter(r -> r.getRegionCode().equals(sidoCode))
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
}
