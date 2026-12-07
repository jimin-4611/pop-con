package com.popcon.ticketing.dto;

import com.popcon.common.constant.Policy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
        @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_COLUMNS) Integer columns,
        @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_ROWS) Integer rows,
        @NotEmpty @Size(max = Policy.SEAT_MAP_MAX_SEATS) List<@NotNull @Valid Seat> seats,
        @NotNull @Size(max = Policy.SEAT_MAP_MAX_FACILITIES) List<@NotNull @Valid Facility> facilities,
        String editorDraft,
        @Size(max = Policy.SEAT_MAX_ROUNDS) List<@NotNull @Valid Round> rounds,
        /** [P][C-10] 행사 공지 (없으면 null) */
        @Size(max = Policy.EVENT_NOTICE_MAX_LENGTH) String notice,
        /** [P][C-05] 소개 태그 (없으면 null). 개수·길이는 EventExtrasWriter가 검사한다 */
        List<String> tags,
        /** [T-18][P] true(또는 null) = 티켓팅(대기실), false = 일반예매(대기실 없이 바로 좌석 선택). 수정 때 null이면 그대로 둔다 */
        Boolean useWaitingRoom) {

    /** 대기실 구분 없이 받던 요청 (등록은 티켓팅으로) */
    public TicketingRegistrationRequest(String title, Category category, String description, String posterUrl,
                                        String venue, String address, LocalDate startDate, LocalDate endDate,
                                        LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
                                        Integer maxPerMember, Integer columns, Integer rows, List<Seat> seats,
                                        List<Facility> facilities, String editorDraft, List<Round> rounds,
                                        String notice, List<String> tags) {
        this(title, category, description, posterUrl, venue, address, startDate, endDate, bookingOpensAt,
                bookingClosesAt, maxPerMember, columns, rows, seats, facilities, editorDraft, rounds, notice, tags, null);
    }

    /** 공지·태그 없이 회차까지 받던 요청 */
    public TicketingRegistrationRequest(String title, Category category, String description, String posterUrl,
                                        String venue, String address, LocalDate startDate, LocalDate endDate,
                                        LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
                                        Integer maxPerMember, Integer columns, Integer rows, List<Seat> seats,
                                        List<Facility> facilities, String editorDraft, List<Round> rounds) {
        this(title, category, description, posterUrl, venue, address, startDate, endDate, bookingOpensAt,
                bookingClosesAt, maxPerMember, columns, rows, seats, facilities, editorDraft, rounds, null, null, null);
    }

    /** [P][T] 회차 없이 등록하던 예전 요청 (행사 1건 = 공연 1회) */
    public TicketingRegistrationRequest(String title, Category category, String description, String posterUrl,
                                        String venue, String address, LocalDate startDate, LocalDate endDate,
                                        LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt,
                                        Integer maxPerMember, Integer columns, Integer rows, List<Seat> seats,
                                        List<Facility> facilities, String editorDraft) {
        this(title, category, description, posterUrl, venue, address, startDate, endDate, bookingOpensAt,
                bookingClosesAt, maxPerMember, columns, rows, seats, facilities, editorDraft, null, null, null, null);
    }

    /** [P][T] 공연 회차 하나. 같은 날 시작·종료한다. cast: 이 회차 출연진 (없으면 null) */
    public record Round(@NotNull LocalDate date, @NotNull LocalTime startsAt, @NotNull LocalTime endsAt,
                        @Size(max = Policy.SCHEDULE_CAST_MAX_LENGTH) String cast) {
        public Round(LocalDate date, LocalTime startsAt, LocalTime endsAt) {
            this(date, startsAt, endsAt, null);
        }
    }

    public enum Category { PERFORMANCE, MOVIE, EXHIBITION, POPUP, COLLAB_CAFE, FESTIVAL }

    public record Seat(@NotBlank @Size(max = 50) String name,
                       @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_COLUMNS) Integer x,
                       @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_ROWS) Integer y,
                       @NotNull @PositiveOrZero @Max(Policy.REGISTRATION_MAX_PRICE) Integer price) {}

    public record Facility(@NotBlank @Size(max = 100) String name,
                           @NotBlank @Pattern(regexp = "[A-Z_]{1,30}") String type,
                           @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_COLUMNS) Integer x,
                           @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_ROWS) Integer y,
                           @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_COLUMNS) Integer width,
                           @NotNull @Min(1) @Max(Policy.SEAT_MAP_MAX_ROWS) Integer height) {}
}
