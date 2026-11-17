package com.popcon.lab.waitingroom.controller;

import com.popcon.lab.waitingroom.WaitingRoomAdmissionScheduler;
import java.time.Instant;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Registers openings for T-18 practice rooms. */
@RestController
@Profile("waiting-room-practice")
public class EnrollEvent {

    private final WaitingRoomAdmissionScheduler scheduler;

    public EnrollEvent(WaitingRoomAdmissionScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @GetMapping("/study/waiting-room/events")
    public List<WaitingRoomAdmissionScheduler.PracticeEvent> events() {
        return scheduler.events();
    }

    @PostMapping("/study/waiting-room/events")
    @ResponseStatus(HttpStatus.CREATED)
    public WaitingRoomAdmissionScheduler.PracticeEvent registerEvent(@RequestBody EventRequest request) {
        if (request.name() == null || request.name().isBlank() || request.opensAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "행사 이름과 오픈 시각을 입력해 주세요.");
        }
        return scheduler.registerEvent(request.name().strip(), request.opensAt());
    }

    @PostMapping("/study/waiting-room/{roomId}/opening")
    public OpeningRequest scheduleOpening(@PathVariable("roomId") long roomId, @RequestBody OpeningRequest request) {
        if (request.opensAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "오픈 시각을 입력해 주세요.");
        }
        return switch (scheduler.scheduleOpening(roomId, request.opensAt())) {
            case UNKNOWN_ROOM -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
            case ALREADY_OPEN -> throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 열린 행사예요.");
            case SCHEDULED -> request;
        };
    }

    public record OpeningRequest(Instant opensAt) {}

    public record EventRequest(String name, Instant opensAt) {}

}
