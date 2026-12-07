package com.popcon.event.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.mapper.EventExtrasMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * [P][C-05][C-10] 관계자가 등록·수정하는 행사 공지·태그·회차 출연진을 검증하고 저장한다.
 * 지정석(TicketingRegistrationService)·입장권(EntryRegistrationService) 등록이 같은 규칙을 쓴다.
 * 호출하는 서비스의 트랜잭션 안에서 부른다 (이 클래스에는 @Transactional을 두지 않는다).
 * 잘못된 입력은 IllegalArgumentException (메시지를 그대로 화면에 보여 준다).
 */
@Component
public class EventExtrasWriter {
    private final EventExtrasMapper mapper;

    public EventExtrasWriter(EventExtrasMapper mapper) {
        this.mapper = mapper;
    }

    /** 공지: 앞뒤 공백을 지우고 비면 null */
    public static String validNotice(String notice) {
        if (notice == null || notice.isBlank()) return null;
        String trimmed = notice.strip();
        if (trimmed.length() > Policy.EVENT_NOTICE_MAX_LENGTH) {
            throw new IllegalArgumentException("행사 공지는 " + Policy.EVENT_NOTICE_MAX_LENGTH + "자까지 쓸 수 있어요.");
        }
        return trimmed;
    }

    /**
     * 태그: 앞의 #과 공백을 지우고, 빈 값·중복을 빼고, 개수·길이를 검사한다. 입력 순서를 지키고 먼저 나온 표기를 남긴다.
     * 중복은 {@link #tagKey}로 판단한다
     */
    public static List<String> validTags(List<String> tags) {
        if (tags == null) return List.of();
        Set<String> seen = new LinkedHashSet<>();
        List<String> result = new ArrayList<>();
        for (String raw : tags) {
            if (raw == null) continue;
            String tag = raw.strip().replaceFirst("^#+", "").strip();
            if (tag.isEmpty()) continue;
            if (tag.length() > Policy.EVENT_TAG_MAX_LENGTH) {
                throw new IllegalArgumentException("태그는 " + Policy.EVENT_TAG_MAX_LENGTH + "자까지 쓸 수 있어요: " + tag);
            }
            if (seen.add(tagKey(tag))) result.add(tag);
        }
        if (result.size() > Policy.EVENT_MAX_TAGS) {
            throw new IllegalArgumentException("태그는 " + Policy.EVENT_MAX_TAGS + "개까지 넣을 수 있어요.");
        }
        return List.copyOf(result);
    }

    /**
     * 태그 중복 판단용 키. event_tag PK 정렬 규칙(utf8mb4_0900_ai_ci)은 대소문자뿐 아니라 악센트(cafe/café)와
     * 전각·반각(ＡＢＣ/ABC)도 같은 값으로 보므로, NFKC로 전각·호환 문자를 펴고 결합 부호를 지운 뒤 소문자로 맞춘다.
     * 한글 음절은 NFD로 풀어도 자모(결합 부호 아님)만 남아 지워지지 않는다
     */
    static String tagKey(String tag) {
        String compatible = Normalizer.normalize(tag, Normalizer.Form.NFKC);
        String withoutMarks = Normalizer.normalize(compatible, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return withoutMarks.toLowerCase(Locale.ROOT);
    }

    /** 회차 출연진: 앞뒤 공백을 지우고 비면 null */
    public static String validCast(String cast) {
        if (cast == null || cast.isBlank()) return null;
        String trimmed = cast.strip();
        if (trimmed.length() > Policy.SCHEDULE_CAST_MAX_LENGTH) {
            throw new IllegalArgumentException("회차 출연진은 " + Policy.SCHEDULE_CAST_MAX_LENGTH + "자까지 쓸 수 있어요.");
        }
        return trimmed;
    }

    /** 대표 행사의 공지·태그를 바꾼다 (태그는 통째로 다시 쓴다). 값은 valid*로 검사한 것을 넘긴다 */
    public void saveEventExtras(long eventId, String notice, List<String> tags) {
        mapper.updateNotice(eventId, notice);
        mapper.deleteTags(eventId);
        if (tags.isEmpty()) return;
        try {
            mapper.insertTags(eventId, tags);
        } catch (DuplicateKeyException e) {
            // tagKey가 정렬 규칙의 모든 동치(예: ß/ss)를 따라가지는 못한다. 남은 경우도 서버 오류가 아니라 입력 오류로 돌려준다
            throw new DuplicateTagException();
        }
    }

    /**
     * 같은 태그로 취급되는 값이 둘 이상이다. IllegalArgumentException 처리기가 있는 컨트롤러는 그 처리기로,
     * 없는 컨트롤러는 @ResponseStatus로 400이 된다
     */
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public static class DuplicateTagException extends IllegalArgumentException {
        DuplicateTagException() {
            super("같은 태그로 취급되는 값이 있어요. 겹치는 태그를 하나만 남겨 주세요.");
        }
    }

    /** 회차 번호별 출연진을 넣는다. 회차 행(event_schedule)을 넣은 뒤에 부른다 */
    public void saveCasts(long eventId, Map<Integer, String> castByRoundNo) {
        castByRoundNo.forEach((roundNo, cast) -> {
            if (cast != null) mapper.updateScheduleCast(eventId, roundNo, cast);
        });
    }

    public String notice(long eventId) {
        return mapper.findNotice(eventId);
    }

    public List<String> tags(long eventId) {
        return mapper.findTags(eventId);
    }

    /** 회차 번호 → 출연진 (출연진이 있는 회차만) */
    public Map<Integer, String> casts(long eventId) {
        Map<Integer, String> casts = new HashMap<>();
        for (var row : mapper.findScheduleCasts(eventId)) casts.put(row.roundNo(), row.cast());
        return casts;
    }
}
