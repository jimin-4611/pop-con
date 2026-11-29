package com.popcon.event.controller;

import com.popcon.event.service.EventScheduleService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/** [P][C-05] 회차 조회, [C-04] 날짜별 바로 예매. 비회원 공개 (SecurityConfig의 GET /api/events/** 규칙) */
@RestController
public class EventScheduleController {

    private final EventScheduleService scheduleService;

    public EventScheduleController(EventScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping("/api/events/{eventId}/schedules")
    public EventScheduleService.Schedules schedules(@PathVariable("eventId") long eventId) {
        EventScheduleService.Schedules schedules = scheduleService.findSchedules(eventId);
        if (schedules == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return schedules;
    }

    /** date = yyyy-MM-dd */
    @GetMapping("/api/events/calendar/bookable")
    public List<EventScheduleService.Bookable> bookable(@RequestParam(name = "date") String date) {
        try {
            return scheduleService.findBookableOn(LocalDate.parse(date));
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "date는 yyyy-MM-dd 형식입니다.");
        }
    }
}
