package com.popcon.ticketing.dto;

import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** [P-03] 등록한 티켓팅 수정 화면의 요청·응답 */
public final class TicketingEditDtos {
    private TicketingEditDtos() {}

    /** version은 수정 화면을 열 때 받은 seat_layout.version (낙관적 락) */
    public record UpdateRequest(@NotNull @Min(0) Integer version,
                                @NotNull @Valid TicketingRegistrationRequest ticketing) {}

    public record UpdateResult(long eventId, long ticketingId, int version, String status) {}

    /** 지금 저장된 좌석·시설. 편집기 상태가 없는 예전 배치도는 이것을 그대로 다시 보내 좌석을 유지한다 */
    public record CurrentLayout(int columns, int rows, int seatCount, List<Seat> seats, List<Facility> facilities) {}

    public record EditView(long ticketingId, long eventId, String status, String rejectReason,
                           String title, String category, String description, String posterUrl,
                           String venue, String address, LocalDate startDate, LocalDate endDate,
                           LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt, int maxPerMember,
                           int version, String editorDraft, CurrentLayout layout,
                           boolean editable, String blockedReason, List<RoundView> rounds,
                           String notice, List<String> tags,
                           /** [T-18][P] false면 일반예매 (대기실 없음) */
                           boolean useWaitingRoom) {}

    /** [P][T] 등록된 회차. 회차 없이 등록한 예전 단일 공연은 회차가 없다 */
    public record RoundView(int roundNo, long ticketingId, LocalDate date, LocalTime startsAt, LocalTime endsAt,
                            String cast) {}
}
