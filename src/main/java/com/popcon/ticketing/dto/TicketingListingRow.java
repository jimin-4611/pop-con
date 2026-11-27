package com.popcon.ticketing.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record TicketingListingRow(long id, String title, String category, String venue, String address,
                                 String description, String imageUrl, Integer minPrice, Integer maxPrice,
                                 LocalDateTime opensAt, LocalDateTime closesAt, int maxPerMember,
                                 LocalDate startDate, LocalDate endDate, boolean ended, long layoutId,
                                 long eventId) {}
