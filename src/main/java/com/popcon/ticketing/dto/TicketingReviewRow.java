package com.popcon.ticketing.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TicketingReviewRow(
        long eventId, String title, String category, String status,
        String organizer, String venue, String address, String description, String posterUrl,
        LocalDate startDate, LocalDate endDate, LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
        Integer minPrice, Integer maxPrice, int maxPerMember, long seatCount,
        LocalDateTime createdAt, LocalDateTime approvedAt, String rejectReason, long roundCount) {}
