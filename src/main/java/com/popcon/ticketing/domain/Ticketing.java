package com.popcon.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "ticketing")
public class Ticketing {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ticketing_id")
    private Long id;

    private Long eventId;
    private Long seatLayoutId;
    private LocalDateTime bookingOpensAt;
    private LocalDateTime bookingClosesAt;
    private Integer maxPerMember;

    protected Ticketing() {}

    public Ticketing(Long eventId, Long seatLayoutId, LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt, Integer maxPerMember) {
        this.eventId = eventId;
        this.seatLayoutId = seatLayoutId;
        this.bookingOpensAt = bookingOpensAt;
        this.bookingClosesAt = bookingClosesAt;
        this.maxPerMember = maxPerMember;
    }

    public Long id() {
        return id;
    }
}
