package com.popcon.lab.waitingroom.dto;

public record WaitingStatus(
        String state,
        Long rank,
        Integer pollAfterSeconds
) {}    