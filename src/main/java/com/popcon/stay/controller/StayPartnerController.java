package com.popcon.stay.controller;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.stay.dto.StayDtos.InventoryRequest;
import com.popcon.stay.dto.StayDtos.InventoryResult;
import com.popcon.stay.dto.StayDtos.InventoryRow;
import com.popcon.stay.dto.StayDtos.PartnerReservationRow;
import com.popcon.stay.dto.StayDtos.PartnerStayRow;
import com.popcon.stay.dto.StayDtos.RoomTypeRequest;
import com.popcon.stay.dto.StayDtos.RoomTypeView;
import com.popcon.stay.dto.StayDtos.StayDetail;
import com.popcon.stay.dto.StayDtos.StayRequest;
import com.popcon.stay.service.StayPartnerService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * [B-01][B-02] 숙소 관계자 API. /api/partner/** 는 SecurityConfig가 ROLE_PARTNER만 통과시키고,
 * STAY 유형·소유자 검증은 StayPartnerService가 DB로 다시 한다.
 */
@RestController
@RequestMapping("/api/partner/stays")
public class StayPartnerController {

    private final StayPartnerService service;

    public StayPartnerController(StayPartnerService service) {
        this.service = service;
    }

    @GetMapping
    public List<PartnerStayRow> myStays(@AuthenticationPrincipal LoginMember member) {
        return service.myStays(StayControllers.memberId(member));
    }

    @PostMapping
    public StayDetail create(@AuthenticationPrincipal LoginMember member, @RequestBody StayRequest request) {
        return service.create(StayControllers.memberId(member), request);
    }

    @GetMapping("/{stayId}")
    public StayDetail detail(@AuthenticationPrincipal LoginMember member, @PathVariable("stayId") long stayId) {
        return service.detail(StayControllers.memberId(member), stayId);
    }

    @PutMapping("/{stayId}")
    public StayDetail update(@AuthenticationPrincipal LoginMember member, @PathVariable("stayId") long stayId,
                             @RequestBody StayRequest request) {
        return service.update(StayControllers.memberId(member), stayId, request);
    }

    @PostMapping("/{stayId}/submit")
    public StayDetail submit(@AuthenticationPrincipal LoginMember member, @PathVariable("stayId") long stayId) {
        return service.submit(StayControllers.memberId(member), stayId);
    }

    @PostMapping("/{stayId}/rooms")
    public RoomTypeView createRoom(@AuthenticationPrincipal LoginMember member, @PathVariable("stayId") long stayId,
                                   @RequestBody RoomTypeRequest request) {
        return service.createRoom(StayControllers.memberId(member), stayId, request);
    }

    @PutMapping("/{stayId}/rooms/{roomTypeId}")
    public RoomTypeView updateRoom(@AuthenticationPrincipal LoginMember member, @PathVariable("stayId") long stayId,
                                   @PathVariable("roomTypeId") long roomTypeId, @RequestBody RoomTypeRequest request) {
        return service.updateRoom(StayControllers.memberId(member), stayId, roomTypeId, request);
    }

    @GetMapping("/{stayId}/rooms/{roomTypeId}/inventory")
    public List<InventoryRow> inventory(@AuthenticationPrincipal LoginMember member,
                                        @PathVariable("stayId") long stayId,
                                        @PathVariable("roomTypeId") long roomTypeId,
                                        @RequestParam(name = "from", required = false)
                                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                        @RequestParam(name = "to", required = false)
                                        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.inventory(StayControllers.memberId(member), stayId, roomTypeId, from, to);
    }

    @PutMapping("/{stayId}/rooms/{roomTypeId}/inventory")
    public InventoryResult openInventory(@AuthenticationPrincipal LoginMember member,
                                         @PathVariable("stayId") long stayId,
                                         @PathVariable("roomTypeId") long roomTypeId,
                                         @RequestBody InventoryRequest request) {
        return service.openInventory(StayControllers.memberId(member), stayId, roomTypeId, request);
    }

    @GetMapping("/{stayId}/reservations")
    public PageResponse<PartnerReservationRow> reservations(@AuthenticationPrincipal LoginMember member,
                                                           @PathVariable("stayId") long stayId,
                                                           @ModelAttribute PageRequest page) {
        return service.reservations(StayControllers.memberId(member), stayId, page);
    }
}
