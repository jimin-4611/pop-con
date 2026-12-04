package com.popcon.event.service;

import com.popcon.common.cache.TtlCache;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Category;
import com.popcon.event.domain.Event;
import com.popcon.event.domain.Region;
import com.popcon.event.domain.Venue;
import com.popcon.event.dto.CalendarDay;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventDetailView;
import com.popcon.event.dto.EventFormats;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.dto.RegionCount;
import com.popcon.event.mapper.EventMapper;
import com.popcon.event.mapper.RegionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 행사 탐색: 홈·목록·캘린더(C-04)·지역별·상세(C-05) */
@Service
public class EventService {

    private static final int HOME_CAROUSEL_SIZE = 7;

    private final EventMapper eventMapper;
    private final RegionMapper regionMapper;
    private final EventViewCounter viewCounter;

    /** 홈 인기 행사: 모든 방문자에게 같은 목록이라 날짜별로 잠깐 캐시한다 (날짜가 바뀌면 배지가 달라지므로 키는 오늘) */
    private final TtlCache<LocalDate, List<EventCard>> popularCache = new TtlCache<>(
            Duration.ofSeconds(Policy.EVENT_POPULAR_CACHE_SECONDS), 2);
    /** 지역 코드 → 이름 (없는 코드는 null). 거의 바뀌지 않는 기준 데이터 */
    private final TtlCache<String, String> regionNames = new TtlCache<>(
            Duration.ofMinutes(Policy.REGION_NAME_CACHE_MINUTES), Policy.REGION_NAME_CACHE_MAX_ENTRIES);

    public EventService(EventMapper eventMapper, RegionMapper regionMapper, EventViewCounter viewCounter) {
        this.eventMapper = eventMapper;
        this.regionMapper = regionMapper;
        this.viewCounter = viewCounter;
    }

    public LocalDate today() {
        return LocalDate.now(Policy.ZONE);
    }

    public List<EventCard> findPopular() {
        // 캐시한 목록을 여러 요청이 같이 읽는다. 받은 쪽에서 목록·카드를 바꾸지 않는다
        return popularCache.get(today(), today -> Collections.unmodifiableList(
                withBadge(eventMapper.findPopular(today, HOME_CAROUSEL_SIZE), today)));
    }

    public PageResponse<EventCard> search(EventSearchCondition condition) {
        LocalDate today = today();
        condition.setToday(today);
        long total = eventMapper.countAll(condition);
        List<EventCard> list = total == 0 ? List.of() : withBadge(eventMapper.findAll(condition), today);
        return new PageResponse<>(list, total, condition);
    }

    /**
     * 상세. 공개 행사가 아니면 null. 읽기만 하므로 트랜잭션을 열지 않는다.
     * 조회수는 여기서 UPDATE하지 않고 메모리에 세어 두었다가 몇 초에 한 번 모아서 더한다
     * ({@link EventViewCounter}, {@link EventViewCountFlusher}). 인기 행사 동시 조회가 같은 행 잠금에 줄 서지 않는다.
     */
    public EventDetailView findDetail(Long eventId) {
        Event event = eventMapper.findById(eventId);
        if (event == null) {
            return null;
        }

        Venue venue = event.getVenueId() == null ? null : eventMapper.findVenueById(event.getVenueId());
        String genreName = event.getGenreId() == null ? null : eventMapper.findGenreName(event.getGenreId());
        String regionLabel = venue == null ? "" : regionLabel(venue);

        EventDetailView view = new EventDetailView(event, venue, genreName, regionLabel,
                eventMapper.findOperatingHours(eventId),
                eventMapper.findLinks(eventId),
                eventMapper.findTags(eventId),
                EventFormats.badge(event.getStartDate(), event.getEndDate(), today()));
        viewCounter.record(eventId);
        return view;
    }

    /** [C-05] 모아 둔 조회수를 DB에 더한다. EventViewCountFlusher만 부른다 */
    @Transactional
    public void addViewCount(long eventId, long delta) {
        eventMapper.addViewCount(eventId, delta);
    }

    /** 캘린더 한 달 칸 (일요일 시작, 6주 고정 아님: 필요한 주만) */
    public List<CalendarDay> buildCalendar(YearMonth month, LocalDate selected, List<EventCard> monthEvents) {
        Map<LocalDate, Integer> opens = new HashMap<>();
        Map<LocalDate, Integer> closes = new HashMap<>();
        for (EventCard e : monthEvents) {
            opens.merge(e.getStartDate(), 1, Integer::sum);
            closes.merge(e.getEndDate(), 1, Integer::sum);
        }
        LocalDate today = today();
        LocalDate first = month.atDay(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
        LocalDate last = month.atEndOfMonth().with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));

        List<CalendarDay> days = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            days.add(new CalendarDay(d, YearMonth.from(d).equals(month), d.equals(today), d.equals(selected),
                    opens.getOrDefault(d, 0), closes.getOrDefault(d, 0)));
        }
        return days;
    }

    /** 그 달과 기간이 겹치는 행사 (캘린더 표시용) */
    public List<EventCard> findInMonth(YearMonth month, Category category) {
        return withBadge(eventMapper.findInPeriod(month.atDay(1), month.atEndOfMonth(), category), today());
    }

    /** 선택한 날짜에 열려 있는 행사 */
    public List<EventCard> filterOnDate(List<EventCard> monthEvents, LocalDate date) {
        return monthEvents.stream()
                .filter(e -> !e.getStartDate().isAfter(date) && !e.getEndDate().isBefore(date))
                .toList();
    }

    public List<RegionCount> findSidoTabs() {
        return regionMapper.findSidoWithEventCount(today());
    }

    public List<RegionCount> findSigunguTabs(String sidoCode) {
        if (sidoCode == null) {
            return List.of();
        }
        return regionMapper.findSigunguWithEventCount(sidoCode, today());
    }

    private String regionLabel(Venue venue) {
        StringBuilder sb = new StringBuilder();
        if (venue.getSidoCode() != null) {
            String sido = regionName(venue.getSidoCode());
            if (sido != null) sb.append(sido);
        }
        if (venue.getSigunguCode() != null) {
            String sigungu = regionName(venue.getSigunguCode());
            if (sigungu != null) sb.append(sb.isEmpty() ? "" : " ").append(sigungu);
        }
        return sb.toString();
    }

    private String regionName(String regionCode) {
        return regionNames.get(regionCode, code -> {
            Region region = regionMapper.findById(code);
            return region == null ? null : region.getName();
        });
    }

    private List<EventCard> withBadge(List<EventCard> cards, LocalDate today) {
        for (EventCard c : cards) {
            c.setBadge(EventFormats.badge(c.getStartDate(), c.getEndDate(), today));
        }
        return cards;
    }
}
