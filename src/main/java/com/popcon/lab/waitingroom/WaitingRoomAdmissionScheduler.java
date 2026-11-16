package com.popcon.lab.waitingroom;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@Profile("waiting-room-practice")
public class WaitingRoomAdmissionScheduler {

    private final WaitingRoomLessonService service;

    public WaitingRoomAdmissionScheduler(WaitingRoomLessonService service) {
        this.service = service;
    }

    @Scheduled(initialDelay = 8_000, fixedDelay = 8_000)
    public void admitOne() {
        if (service.settoken(42L) != null) {
            System.out.println("42번 방에서 한 명 입장 허용");
        }
    }
}