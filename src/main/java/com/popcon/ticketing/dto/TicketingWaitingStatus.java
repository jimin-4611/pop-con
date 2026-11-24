package com.popcon.ticketing.dto;

public record TicketingWaitingStatus(State state, Long rank, Integer pollAfterSeconds, Long estimatedWaitSeconds) {
    public enum State { WAITING, ADMITTED, IDLE, NOT_OPEN, CLOSED }

    public static TicketingWaitingStatus terminal(State state) {
        return new TicketingWaitingStatus(state, null, null, null);
    }
}
