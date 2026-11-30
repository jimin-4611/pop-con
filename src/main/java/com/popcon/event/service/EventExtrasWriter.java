package com.popcon.event.service;

import com.popcon.common.constant.Policy;
import com.popcon.event.mapper.EventExtrasMapper;
import org.springframework.stereotype.Component;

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

    /** 태그: 앞의 #과 공백을 지우고, 빈 값·중복(대소문자 무시)을 빼고, 개수·길이를 검사한다. 입력 순서를 지킨다 */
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
            if (seen.add(tag.toLowerCase(Locale.ROOT))) result.add(tag);
        }
        if (result.size() > Policy.EVENT_MAX_TAGS) {
            throw new IllegalArgumentException("태그는 " + Policy.EVENT_MAX_TAGS + "개까지 넣을 수 있어요.");
        }
        return List.copyOf(result);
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
        if (!tags.isEmpty()) mapper.insertTags(eventId, tags);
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
