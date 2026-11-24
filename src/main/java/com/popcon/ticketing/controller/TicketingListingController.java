package com.popcon.ticketing.controller;

import com.popcon.ticketing.service.TicketingListingService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TicketingListingController {
    private final TicketingListingService service;

    public TicketingListingController(TicketingListingService service) {
        this.service = service;
    }

    @GetMapping(value = "/api/ticketing", params = "!id")
    public TicketingListingService.Listing list() {
        return service.list();
    }

    @GetMapping(value = "/api/ticketing", params = "id")
    public TicketingListingService.Detail detail(@RequestParam("id") long id) {
        var detail = service.findDetail(id);
        if (detail == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return detail;
    }
}
