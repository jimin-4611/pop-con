package com.popcon.lab.waitingroom.controller;

import com.popcon.lab.waitingroom.WaitingRoomAdmissionScheduler;
import java.time.Instant;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Configures the opening time of the T-18 practice room. */
@RestController
@Profile("waiting-room-practice")
public class EnrollEvent {

    private final WaitingRoomAdmissionScheduler scheduler;

    public EnrollEvent(WaitingRoomAdmissionScheduler scheduler) {
        this.scheduler = scheduler;
    }

    @PostMapping("/study/waiting-room/42/opening")
    public OpeningRequest scheduleOpening(@RequestBody OpeningRequest request) {
        if (request.opensAt() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "오픈 시각을 입력해 주세요.");
        }
        if (!scheduler.scheduleOpening(request.opensAt())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "42번 회차가 이미 열렸어요.");
        }
        return request;
    }

    public record OpeningRequest(Instant opensAt) {
    }
}
