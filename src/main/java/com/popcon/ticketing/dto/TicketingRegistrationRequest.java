package com.popcon.ticketing.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record TicketingRegistrationRequest(
        @NotBlank @Size(max = 200) String title,
        @NotNull Category category,
        @NotBlank @Size(max = 10000) String description,
        @Size(max = 500) String posterUrl,
        @NotBlank @Size(max = 100) String venue,
        @NotBlank @Size(max = 200) String address,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull LocalDateTime bookingOpensAt,
        @NotNull LocalDateTime bookingClosesAt,
        @NotNull @Min(1) @Max(4) Integer maxPerMember,
        @NotNull @Min(1) @Max(50) Integer columns,
        @NotNull @Min(1) @Max(50) Integer rows,
        @NotEmpty @Size(max = 2500) List<@NotNull @Valid Seat> seats,
        @NotNull @Size(max = 2500) List<@NotNull @Valid Facility> facilities) {

    public enum Category { PERFORMANCE, MOVIE, EXHIBITION, POPUP, COLLAB_CAFE, FESTIVAL }

    public record Seat(@NotBlank @Size(max = 50) String name,
                       @NotNull @Min(1) @Max(50) Integer x,
                       @NotNull @Min(1) @Max(50) Integer y,
                       @NotNull @PositiveOrZero Integer price) {}

    public record Facility(@NotBlank @Size(max = 100) String name,
                           @NotBlank @Pattern(regexp = "[A-Z_]{1,30}") String type,
                           @NotNull @Min(1) @Max(50) Integer x,
                           @NotNull @Min(1) @Max(50) Integer y,
                           @NotNull @Min(1) @Max(50) Integer width,
                           @NotNull @Min(1) @Max(50) Integer height) {}
}
