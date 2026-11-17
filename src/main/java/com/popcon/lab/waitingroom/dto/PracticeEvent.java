package com.popcon.lab.waitingroom.dto;

import java.time.Instant;

public record PracticeEvent(long roomId, String name, Instant opensAt, boolean opened) {}
