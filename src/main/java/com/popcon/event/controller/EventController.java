package com.popcon.event.controller;

import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Category;
import com.popcon.event.dto.CalendarDay;
import com.popcon.event.dto.EventCard;
import com.popcon.event.dto.EventDetailView;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.service.EventService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/** 비회원도 볼 수 있는 행사 화면 (`/`, `/events/**`) */
@Controller
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    /** 홈: 인기 캐러셀 + 최신 목록 */
    @GetMapping("/")
    public String home(Model model) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setSize(8);
        model.addAttribute("carousel", eventService.findPopular());
        model.addAttribute("latest", eventService.search(condition).getContent());
        model.addAttribute("categories", Category.values());
        model.addAttribute("nav", "browse");
        return "event/home";
    }

    /** 둘러보기 목록: 카테고리·검색어·정렬·페이지 */
    @GetMapping("/events")
    public String list(@RequestParam(name = "category", required = false) String category,
                       @RequestParam(name = "q", required = false) String q,
                       @RequestParam(name = "sort", required = false) String sort,
                       @RequestParam(name = "page", defaultValue = "1") int page,
                       Model model) {
        EventSearchCondition condition = new EventSearchCondition();
        condition.setCategory(Category.fromParam(category));
        condition.setKeyword(q);
        condition.setSort(parseSort(sort));
        condition.setPage(page);

        PageResponse<EventCard> result = eventService.search(condition);
        model.addAttribute("result", result);
        model.addAttribute("cond", condition);
        model.addAttribute("categories", Category.values());
        model.addAttribute("nav", "browse");
        return "event/list";
    }

    /** C-04 일정 캘린더 */
    @GetMapping("/events/calendar")
    public String calendar(@RequestParam(name = "month", required = false) String month,
                           @RequestParam(name = "date", required = false) String date,
                           @RequestParam(name = "category", required = false) String category,
                           Model model) {
        LocalDate today = eventService.today();
        YearMonth ym = parseMonth(month, YearMonth.from(today));
        LocalDate selected = parseDate(date);
        if (selected == null || !YearMonth.from(selected).equals(ym)) {
            selected = YearMonth.from(today).equals(ym) ? today : ym.atDay(1);
        }
        Category cat = Category.fromParam(category);

        List<EventCard> monthEvents = eventService.findInMonth(ym, cat);
        List<CalendarDay> days = eventService.buildCalendar(ym, selected, monthEvents);

        model.addAttribute("month", ym);
        model.addAttribute("prevMonth", ym.minusMonths(1));
        model.addAttribute("nextMonth", ym.plusMonths(1));
        model.addAttribute("selected", selected);
        model.addAttribute("days", days);
        model.addAttribute("dayEvents", eventService.filterOnDate(monthEvents, selected));
        model.addAttribute("category", cat);
        model.addAttribute("categories", Category.values());
        model.addAttribute("nav", "calendar");
        return "event/calendar";
    }

    /** 지역별 탐색 (목업의 "지도 탐색"에서 지도 대신 지역 탭) */
    @GetMapping("/events/region")
    public String region(@RequestParam(name = "sido", required = false) String sido,
                         @RequestParam(name = "sigungu", required = false) String sigungu,
                         @RequestParam(name = "category", required = false) String category,
                         @RequestParam(name = "page", defaultValue = "1") int page,
                         Model model) {
        var sidoTabs = eventService.findSidoTabs();
        String sidoCode = (sido == null || sido.isBlank())
                ? (sidoTabs.isEmpty() ? null : sidoTabs.get(0).getRegionCode())
                : sido;

        EventSearchCondition condition = new EventSearchCondition();
        condition.setSidoCode(sidoCode);
        condition.setSigunguCode(sigungu);
        condition.setCategory(Category.fromParam(category));
        condition.setSort(EventSearchCondition.Sort.ENDING);
        condition.setPage(page);

        model.addAttribute("sidoTabs", sidoTabs);
        model.addAttribute("sigunguTabs", eventService.findSigunguTabs(sidoCode));
        model.addAttribute("result", eventService.search(condition));
        model.addAttribute("cond", condition);
        model.addAttribute("categories", Category.values());
        model.addAttribute("nav", "region");
        return "event/region";
    }

    /** C-05 행사 상세 */
    @GetMapping("/events/{eventId}")
    public String detail(@PathVariable("eventId") Long eventId, Model model) {
        EventDetailView detail = eventService.findDetail(eventId);
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("d", detail);
        model.addAttribute("nav", "browse");
        return "event/detail";
    }

    private EventSearchCondition.Sort parseSort(String sort) {
        if (sort == null) return EventSearchCondition.Sort.LATEST;
        try {
            return EventSearchCondition.Sort.valueOf(sort.toUpperCase());
        } catch (IllegalArgumentException e) {
            return EventSearchCondition.Sort.LATEST;
        }
    }

    private YearMonth parseMonth(String value, YearMonth fallback) {
        if (value == null) return fallback;
        try {
            return YearMonth.parse(value);
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }

    private LocalDate parseDate(String value) {
        if (value == null) return null;
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
