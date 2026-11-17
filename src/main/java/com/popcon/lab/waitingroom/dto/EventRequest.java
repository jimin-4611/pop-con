package com.popcon.lab.waitingroom.dto;

import java.time.Instant;

public record EventRequest(String name, Instant opensAt) {}
