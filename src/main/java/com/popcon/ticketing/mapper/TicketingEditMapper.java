package com.popcon.ticketing.mapper;

import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * [P-03] 등록한 티켓팅 수정. 배치도는 seat_layout.version 낙관적 락으로만 바꾼다 (AGENTS.md 4장 ③).
 * [P][T] 회차 행사는 대표(1회차) 배치도 version이 회차 묶음 전체의 잠금이고, 2회차부터는 대표를 복사해 만든다.
 */
@Mapper
public interface TicketingEditMapper {

    record EditTarget(long ticketingId, long eventId, long layoutId, Long venueId, Long ownerMemberId,
                      String status, String rejectReason, String title, String category, String description,
                      String posterUrl, String venue, String address, LocalDate startDate, LocalDate endDate,
                      LocalDateTime bookingOpensAt, LocalDateTime bookingClosesAt, int maxPerMember,
                      int version, String editorDraft, int gridColumns, int gridRows) {}

    record EventChange(String title, String normalizedTitle, String category, String description,
                       String posterUrl, String posterSource, LocalDate startDate, LocalDate endDate,
                       int minPrice, int maxPrice, int maxPerMember, long venueId) {}

    /** venue insert 결과를 돌려받기 위한 파라미터 객체 */
    final class NewVenue {
        public Long venueId;
        public final String name;
        public final String address;
        public final long createdBy;
        public final String sidoCode;
        public final String sigunguCode;

        public NewVenue(String name, String address, long createdBy, String sidoCode, String sigunguCode) {
            this.name = name;
            this.address = address;
            this.createdBy = createdBy;
            this.sidoCode = sidoCode;
            this.sigunguCode = sigunguCode;
        }
    }

    /** [P][T] 회차 하나: event_schedule 행과 그 회차 티켓팅·행사·배치도 */
    record RoundRow(int roundNo, long ticketingId, long eventId, long layoutId,
                    LocalDateTime startsAt, LocalDateTime endsAt) {}

    /** INSERT 결과 ID를 돌려받기 위한 파라미터 객체들 */
    final class NewLayout {
        public Long layoutId;
        public final long fromLayoutId;

        public NewLayout(long fromLayoutId) {
            this.fromLayoutId = fromLayoutId;
        }
    }

    final class NewRoundEvent {
        public Long eventId;
        public final long headEventId;
        public final long layoutId;
        public final LocalDate date;

        public NewRoundEvent(long headEventId, long layoutId, LocalDate date) {
            this.headEventId = headEventId;
            this.layoutId = layoutId;
            this.date = date;
        }
    }

    final class NewTicketing {
        public long ticketingId;
        public final long eventId;
        public final long layoutId;
        public final LocalDateTime opensAt;
        public final LocalDateTime closesAt;
        public final int maxPerMember;
        public final LocalDateTime showStartsAt;
        public final LocalDateTime showEndsAt;

        public NewTicketing(long eventId, long layoutId, LocalDateTime opensAt, LocalDateTime closesAt,
                            int maxPerMember, LocalDateTime showStartsAt, LocalDateTime showEndsAt) {
            this.eventId = eventId;
            this.layoutId = layoutId;
            this.opensAt = opensAt;
            this.closesAt = closesAt;
            this.maxPerMember = maxPerMember;
            this.showStartsAt = showStartsAt;
            this.showEndsAt = showEndsAt;
        }
    }

    /** 어느 회차의 티켓팅 ID로 열어도 대표(1회차) 티켓팅을 돌려준다 */
    EditTarget findTarget(@Param("ticketingId") long ticketingId);

    /** 대표 행사의 회차 (회차 번호 순). 회차 없이 등록한 예전 단일 공연은 빈 목록 */
    List<RoundRow> findRounds(@Param("headEventId") long headEventId);

    List<Seat> findSeats(@Param("layoutId") long layoutId);

    List<Facility> findFacilities(@Param("layoutId") long layoutId);

    /** 예매·선점·그룹 예매·대기열·추첨 흔적. 응모 없이 취소된 추첨은 흔적이 아니다 */
    boolean hasSaleTrace(@Param("eventId") long eventId, @Param("layoutId") long layoutId);

    /** 반환 행 수가 0이면 다른 곳에서 먼저 수정한 것 */
    int bumpLayout(@Param("layoutId") long layoutId, @Param("version") int version, @Param("name") String name,
                   @Param("gridColumns") int gridColumns, @Param("gridRows") int gridRows,
                   @Param("editorDraft") String editorDraft);

    List<Long> findSeatIds(@Param("layoutId") long layoutId);

    /** 잠근 좌석의 지금 상태 (좌석 ID 순) */
    List<String> lockSeats(@Param("seatIds") List<Long> seatIds);

    int updateVenue(@Param("venueId") long venueId, @Param("ownerId") long ownerId,
                    @Param("name") String name, @Param("address") String address,
                    @Param("sidoCode") String sidoCode, @Param("sigunguCode") String sigunguCode);

    int insertVenue(NewVenue venue);

    int updateEvent(@Param("eventId") long eventId, @Param("ownerId") long ownerId,
                    @Param("change") EventChange change, @Param("editable") Collection<String> editableStatuses);

    int deleteSeats(@Param("layoutId") long layoutId);

    int deleteObjects(@Param("layoutId") long layoutId);

    int insertSeats(@Param("layoutId") long layoutId, @Param("seats") List<Seat> seats);

    int insertObjects(@Param("layoutId") long layoutId, @Param("facilities") List<Facility> facilities);

    /** 배치도 행(이름·크기·편집기 상태·version)을 복사해 새 배치도를 만든다 */
    int cloneLayout(NewLayout layout);

    /** 대표 배치도의 이름·크기·편집기 상태·version을 회차 배치도에 그대로 맞춘다 */
    int copyLayoutFrom(@Param("fromLayoutId") long fromLayoutId, @Param("layoutId") long layoutId);

    int cloneSeats(@Param("fromLayoutId") long fromLayoutId, @Param("layoutId") long layoutId);

    int cloneObjects(@Param("fromLayoutId") long fromLayoutId, @Param("layoutId") long layoutId);

    int insertRoundEvent(NewRoundEvent event);

    /** 대표 행사의 내용·상태를 회차 행사에 그대로 맞춘다. 기간은 그 회차 날짜 하루 */
    int copyRoundEvent(@Param("headEventId") long headEventId, @Param("eventId") long eventId,
                       @Param("date") LocalDate date);

    int insertTicketing(NewTicketing ticketing);

    /** [T-18][P] 대표 행사와 그 회차들의 티켓팅을 티켓팅(대기실)·일반예매로 한꺼번에 정한다 */
    int setWaitingRoom(@Param("headEventId") long headEventId, @Param("useWaitingRoom") boolean useWaitingRoom);

    /** [T-18][P] 이 티켓팅이 대기실을 쓰는지. 없으면 null */
    Boolean findWaitingRoom(@Param("ticketingId") long ticketingId);

    int updateRoundTicketing(@Param("ticketingId") long ticketingId, @Param("opensAt") LocalDateTime opensAt,
                             @Param("closesAt") LocalDateTime closesAt, @Param("maxPerMember") int maxPerMember,
                             @Param("showStartsAt") LocalDateTime showStartsAt,
                             @Param("showEndsAt") LocalDateTime showEndsAt);

    int deleteSchedules(@Param("headEventId") long headEventId);

    int insertSchedule(@Param("headEventId") long headEventId, @Param("ticketingId") long ticketingId,
                       @Param("roundNo") int roundNo, @Param("startsAt") LocalDateTime startsAt,
                       @Param("endsAt") LocalDateTime endsAt);

    int deleteTicketing(@Param("ticketingId") long ticketingId);

    /** [P][L] 응모 없이 취소된 추첨 행 (회차를 지우기 전) */
    int deleteEmptyCancelledLottery(@Param("eventId") long eventId);

    int deleteRoundEvent(@Param("headEventId") long headEventId, @Param("eventId") long eventId);

    int deleteLayout(@Param("layoutId") long layoutId);
}
