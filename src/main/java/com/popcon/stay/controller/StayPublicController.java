package com.popcon.stay.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.stay.dto.StayDtos.AvailabilityResponse;
import com.popcon.stay.dto.StayDtos.NearbyResponse;
import com.popcon.stay.dto.StayDtos.RegionOption;
import com.popcon.stay.dto.StayDtos.ReviewView;
import com.popcon.stay.dto.StayDtos.StayDetail;
import com.popcon.stay.service.StayQueryService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** [B-03] 행사 근처 숙소, 숙소 상세·빈방·리뷰. 비회원 공개 (SecurityConfig: GET /api/events/**, /api/stays/**) */
@RestController
public class StayPublicController {

    private final StayQueryService service;

    public StayPublicController(StayQueryService service) {
        this.service = service;
    }

    @GetMapping("/api/events/{eventId}/stays")
    public NearbyResponse nearby(@PathVariable("eventId") long eventId) {
        return service.nearby(eventId);
    }

    /** 숙소 등록 화면의 지역 고르기. parent가 없으면 시·도, 있으면 그 시·도의 시·군·구 */
    @GetMapping("/api/stays/regions")
    public List<RegionOption> regions(@RequestParam(name = "parent", required = false) String parent) {
        return service.regions(parent);
    }

    @GetMapping("/api/stays/{stayId}")
    public StayDetail detail(@PathVariable("stayId") long stayId) {
        return service.detail(stayId);
    }

    @GetMapping("/api/stays/{stayId}/availability")
    public AvailabilityResponse availability(@PathVariable("stayId") long stayId,
                                             @RequestParam("checkIn") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkIn,
                                             @RequestParam("checkOut") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate checkOut) {
        return service.availability(stayId, checkIn, checkOut);
    }

    @GetMapping("/api/stays/{stayId}/reviews")
    public PageResponse<ReviewView> reviews(@PathVariable("stayId") long stayId, @ModelAttribute PageRequest page) {
        return service.reviews(stayId, page);
    }
}
