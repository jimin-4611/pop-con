package com.popcon.recommend.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.domain.Category;
import com.popcon.recommend.dto.PreferenceDtos.Option;
import com.popcon.recommend.dto.PreferenceDtos.PreferenceView;
import com.popcon.recommend.mapper.PreferenceMapper;
import com.popcon.recommend.mapper.PreferenceMapper.PreferenceRow;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * [R-02] 관심사 고르기 (가입 직후 안내 창, 내 정보 메뉴). 고른 값은 추천(R-01) 점수의 초기값이 된다.
 * 저장은 종류(CATEGORY / REGION)별로 지우고 다시 넣는다.
 * TODO(확인 필요): 장르(GENRE) 고르기 화면은 아직 없다 (DDL은 지원).
 */
@Service
public class PreferenceService {

    public static final String CATEGORY = "CATEGORY";
    public static final String REGION = "REGION";

    private final PreferenceMapper mapper;

    public PreferenceService(PreferenceMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PreferenceView get(long memberId) {
        List<PreferenceRow> rows = mapper.findByMember(memberId);
        List<String> categories = values(rows, CATEGORY);
        List<String> regions = values(rows, REGION);
        return new PreferenceView(categories, regions, !rows.isEmpty(), categoryOptions(),
                mapper.findSidoOptions().stream().map(r -> new Option(r.regionCode(), r.name())).toList(),
                Policy.PREFERENCE_MAX_CATEGORIES, Policy.PREFERENCE_MAX_REGIONS);
    }

    @Transactional
    public PreferenceView update(long memberId, List<String> categories, List<String> regions) {
        List<String> cats = normalizeCategories(categories);
        List<String> sido = normalizeRegions(regions);
        mapper.deleteByMember(memberId, CATEGORY);
        mapper.deleteByMember(memberId, REGION);
        if (!cats.isEmpty()) mapper.insertValues(memberId, CATEGORY, cats);
        if (!sido.isEmpty()) mapper.insertValues(memberId, REGION, sido);
        return get(memberId);
    }

    static List<String> normalizeCategories(List<String> raw) {
        List<String> result = new ArrayList<>();
        for (String value : distinct(raw)) {
            Category category = Category.fromParam(value);
            if (category == null) {
                throw new RecommendException(HttpStatus.BAD_REQUEST, "알 수 없는 카테고리예요: " + value);
            }
            if (!result.contains(category.name())) result.add(category.name());
        }
        if (result.size() > Policy.PREFERENCE_MAX_CATEGORIES) {
            throw new RecommendException(HttpStatus.BAD_REQUEST,
                    "카테고리는 " + Policy.PREFERENCE_MAX_CATEGORIES + "개까지 고를 수 있어요.");
        }
        return result;
    }

    List<String> normalizeRegions(List<String> raw) {
        List<String> result = distinct(raw);
        if (result.size() > Policy.PREFERENCE_MAX_REGIONS) {
            throw new RecommendException(HttpStatus.BAD_REQUEST,
                    "지역은 " + Policy.PREFERENCE_MAX_REGIONS + "곳까지 고를 수 있어요.");
        }
        if (!result.isEmpty() && mapper.countSido(result) != result.size()) {
            throw new RecommendException(HttpStatus.BAD_REQUEST, "알 수 없는 지역이 있어요.");
        }
        return result;
    }

    static List<Option> categoryOptions() {
        return Arrays.stream(Category.values()).map(c -> new Option(c.name(), c.getLabel())).toList();
    }

    private static List<String> values(List<PreferenceRow> rows, String type) {
        return rows.stream().filter(r -> type.equals(r.prefType())).map(PreferenceRow::prefValue).toList();
    }

    private static List<String> distinct(List<String> raw) {
        if (raw == null) return List.of();
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String value : raw) {
            if (value != null && !value.isBlank()) set.add(value.trim().toUpperCase(Locale.ROOT));
        }
        return new ArrayList<>(set);
    }
}
