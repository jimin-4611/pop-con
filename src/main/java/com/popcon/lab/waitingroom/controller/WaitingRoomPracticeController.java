package com.popcon.lab.waitingroom.controller;

import com.popcon.lab.waitingroom.service.WaitingRoomPracticeService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("waiting-room-practice")
public class WaitingRoomPracticeController {

    private final WaitingRoomPracticeService service;

    public WaitingRoomPracticeController(WaitingRoomPracticeService service) {
        this.service = service;
    }

    @GetMapping("/study/waiting-room/{roomId}/members/{memberId}")
    public String status(
            @PathVariable("roomId") long roomId,
            @PathVariable("memberId") long memberId
    ) {
        return "연결 확인";
    }
}