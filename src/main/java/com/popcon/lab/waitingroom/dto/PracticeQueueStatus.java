package com.popcon.lab.waitingroom.dto;

public record PracticeQueueStatus(State state, Long ahead, String admissionToken, Long remainingSeconds) {

    public enum State {
        IDLE, WAITING, ADMITTED
    }
}
