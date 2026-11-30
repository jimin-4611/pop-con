package com.popcon.event.service;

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
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 행사 탐색: 홈·목록·캘린더(C-04)·지역별·상세(C-05) */
@Service
public class EventService {

    private static final int HOME_CAROUSEL_SIZE = 7;

    private final EventMapper eventMapper;
    private final RegionMapper regionMapper;

    public EventService(EventMapper eventMapper, RegionMapper regionMapper) {
        this.eventMapper = eventMapper;
        this.regionMapper = regionMapper;
    }

    public LocalDate today() {
        return LocalDate.now(Policy.ZONE);
    }

    public List<EventCard> findPopular() {
        LocalDate today = today();
        return withBadge(eventMapper.findPopular(today, HOME_CAROUSEL_SIZE), today);
    }

    public PageResponse<EventCard> search(EventSearchCondition condition) {
        LocalDate today = today();
        condition.setToday(today);
        long total = eventMapper.countAll(condition);
        List<EventCard> list = total == 0 ? List.of() : withBadge(eventMapper.findAll(condition), today);
        return new PageResponse<>(list, total, condition);
    }

    /**
     * 상세. 조회수는 같은 트랜잭션에서 +1. 공개 행사가 아니면 null.
     * 조회수 UPDATE는 행 잠금을 커밋까지 쥐므로 다른 조회를 다 끝낸 뒤 마지막에 한다 (인기 행사 동시 조회가 덜 줄 선다)
     */
    @Transactional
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
        eventMapper.increaseViewCount(eventId);
        return view;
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
            Region sido = regionMapper.findById(venue.getSidoCode());
            if (sido != null) sb.append(sido.getName());
        }
        if (venue.getSigunguCode() != null) {
            Region sigungu = regionMapper.findById(venue.getSigunguCode());
            if (sigungu != null) sb.append(sb.isEmpty() ? "" : " ").append(sigungu.getName());
        }
        return sb.toString();
    }

    private List<EventCard> withBadge(List<EventCard> cards, LocalDate today) {
        for (EventCard c : cards) {
            c.setBadge(EventFormats.badge(c.getStartDate(), c.getEndDate(), today));
        }
        return cards;
    }
}
