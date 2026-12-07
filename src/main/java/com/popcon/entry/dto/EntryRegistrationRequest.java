package com.popcon.entry.dto;

import com.popcon.common.constant.Policy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * [P] 일반예매(입장권, sale_type = ENTRY) 행사 등록 요청 (EventRegistrationPage 일반예매 · 인원 예약).
 * 방문 시간대(slot) 하나 = 회차(event_schedule) 1건 + 그 회차 입장권 권종(entry_ticket_type) 1건 (정원 = 판매 수량).
 */
public record EntryRegistrationRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank String category,
        @NotBlank @Size(max = 10000) String description,
        @Size(max = 500) String posterUrl,
        @NotBlank @Size(max = 100) String venue,
        @NotBlank @Size(max = 200) String address,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate,
        @NotNull LocalDateTime bookingOpensAt,
        @NotNull LocalDateTime bookingClosesAt,
        @NotNull @Min(1) @Max(4) Integer maxPerMember,
        @NotNull @PositiveOrZero @Max(Policy.REGISTRATION_MAX_PRICE) Integer price,
        @NotEmpty @Size(max = 200) List<@NotNull @Valid Slot> slots,
        /** [P][C-10] 행사 공지 (없으면 null) */
        @Size(max = Policy.EVENT_NOTICE_MAX_LENGTH) String notice,
        /** [P][C-05] 소개 태그 (없으면 null). 개수·길이는 EventExtrasWriter가 검사한다 */
        List<String> tags) {

    /** 공지·태그 없이 받던 요청 */
    public EntryRegistrationRequest(String title, String category, String description, String posterUrl,
                                    String venue, String address, LocalDate startDate, LocalDate endDate,
                                    LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
                                    Integer maxPerMember, Integer price, List<Slot> slots) {
        this(title, category, description, posterUrl, venue, address, startDate, endDate, bookingOpensAt,
                bookingClosesAt, maxPerMember, price, slots, null, null);
    }

    /** cast: 이 회차(방문 시간대) 출연진 (없으면 null) */
    public record Slot(@NotNull LocalDate date,
                       @NotNull LocalTime startsAt,
                       @NotNull LocalTime endsAt,
                       @NotNull @Min(1) @Max(100_000) Integer capacity,
                       @Size(max = Policy.SCHEDULE_CAST_MAX_LENGTH) String cast) {
        public Slot(LocalDate date, LocalTime startsAt, LocalTime endsAt, Integer capacity) {
            this(date, startsAt, endsAt, capacity, null);
        }
    }
}
