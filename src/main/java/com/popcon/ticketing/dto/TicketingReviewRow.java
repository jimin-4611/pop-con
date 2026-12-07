package com.popcon.ticketing.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TicketingReviewRow(
        long eventId, String title, String category, String status,
        String organizer, String venue, String address, String description, String posterUrl,
        LocalDate startDate, LocalDate endDate, LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
        Integer minPrice, Integer maxPrice, int maxPerMember, long seatCount,
        LocalDateTime createdAt, LocalDateTime approvedAt, String rejectReason, long roundCount,
        /** [P] 대표 배치도 version. 승인할 때 그대로 보내 관리자가 본 내용인지 확인한다 */
        int version) {}
