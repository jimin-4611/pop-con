package com.popcon.lottery.mapper;

import org.apache.ibatis.annotations.AutomapConstructor;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [L-01~L-05] 추첨 판매 (lottery, lottery_entry, lottery_entry_grade, lottery_win_seat).
 * 회차 = 행사(event_id), 등급 = 좌석 가격(layout_seat.price).
 * 잠금 순서: 추첨 → 좌석(seat_id 오름차순) → 응모·당첨 좌석. 응모는 추첨 행을 공유 잠금(FOR SHARE)해 추첨과 겹치지 않게 한다.
 */
@Mapper
public interface LotteryMapper {

    record LotteryRow(long lotteryId, long eventId, LocalDateTime entryOpensAt, LocalDateTime entryClosesAt,
                      LocalDateTime drawAt, int maxQty, String status, LocalDateTime drawnAt) {}

    record EntryRow(long entryId, long lotteryId, long memberId, int qty, String status, LocalDateTime payDeadlineAt,
                    LocalDateTime resultAt, LocalDateTime createdAt) {}

    record EntryGrade(long entryId, int price, int priority) {}

    record PriceCount(int price, int total) {}

    /** 추첨에 쓸 빈 좌석 (연석 고르기용 위치 포함) */
    record DrawSeat(long seatId, int price, int gridRow, int gridColumn) {}

    record WinSeatRow(long winSeatId, long lotteryId, long entryId, long memberId, long seatId, String status,
                      Long reservationId, LocalDateTime payDeadlineAt) {}

    record MyEntryRow(long entryId, long lotteryId, long eventId, long ticketingId, String title, String venue,
                      LocalDateTime showStartsAt, int qty, String status, LocalDateTime drawAt,
                      LocalDateTime payDeadlineAt, LocalDateTime createdAt, Integer roundNo) {}

    record WinSeatView(long winSeatId, long entryId, long seatId, String seatName, int price, String status,
                       Long reservationId) {}

    /** 관계자·관리자 추첨 설정 화면의 티켓팅 한 줄. roundNo: [P][T] 회차 (없으면 null) */
    record ManageRow(long ticketingId, long eventId, String title, String eventStatus, LocalDateTime opensAt,
                     LocalDateTime closesAt, LocalDateTime showStartsAt, int maxPerMember, Long ownerMemberId,
                     Long lotteryId, LocalDateTime entryOpensAt, LocalDateTime entryClosesAt, LocalDateTime drawAt,
                     Integer maxQty, String lotteryStatus, int entryCount, Integer roundNo) {

        @AutomapConstructor
        public ManageRow {
        }

        public ManageRow(long ticketingId, long eventId, String title, String eventStatus, LocalDateTime opensAt,
                         LocalDateTime closesAt, LocalDateTime showStartsAt, int maxPerMember, Long ownerMemberId,
                         Long lotteryId, LocalDateTime entryOpensAt, LocalDateTime entryClosesAt,
                         LocalDateTime drawAt, Integer maxQty, String lotteryStatus, int entryCount) {
            this(ticketingId, eventId, title, eventStatus, opensAt, closesAt, showStartsAt, maxPerMember,
                    ownerMemberId, lotteryId, entryOpensAt, entryClosesAt, drawAt, maxQty, lotteryStatus, entryCount,
                    null);
        }
    }

    final class NewLottery {
        public Long lotteryId;
        public final long eventId;
        public final LocalDateTime entryOpensAt;
        public final LocalDateTime entryClosesAt;
        public final LocalDateTime drawAt;
        public final int maxQty;

        public NewLottery(long eventId, LocalDateTime entryOpensAt, LocalDateTime entryClosesAt, LocalDateTime drawAt,
                          int maxQty) {
            this.eventId = eventId;
            this.entryOpensAt = entryOpensAt;
            this.entryClosesAt = entryClosesAt;
            this.drawAt = drawAt;
            this.maxQty = maxQty;
        }
    }

    final class NewEntry {
        public Long entryId;
        public final long lotteryId;
        public final long memberId;
        public final int qty;

        public NewEntry(long lotteryId, long memberId, int qty) {
            this.lotteryId = lotteryId;
            this.memberId = memberId;
            this.qty = qty;
        }
    }

    LotteryRow findByEvent(@Param("eventId") long eventId);

    LotteryRow findById(@Param("lotteryId") long lotteryId);

    LotteryRow lockLottery(@Param("lotteryId") long lotteryId);

    LotteryRow lockLotterySkipLocked(@Param("lotteryId") long lotteryId);

    /** 응모 중에는 공유 잠금. 추첨(FOR UPDATE)이 진행 중이면 기다렸다가 다시 판단한다 */
    LotteryRow lockLotteryShared(@Param("lotteryId") long lotteryId);

    int insertLottery(NewLottery lottery);

    /** 추첨 전(READY·OPEN·CLOSED) 또는 취소된 추첨의 일정 바꾸기. 상태는 READY로 */
    int updateSchedule(@Param("lotteryId") long lotteryId, @Param("entryOpensAt") LocalDateTime entryOpensAt,
                       @Param("entryClosesAt") LocalDateTime entryClosesAt, @Param("drawAt") LocalDateTime drawAt,
                       @Param("maxQty") int maxQty);

    int cancelLottery(@Param("lotteryId") long lotteryId);

    int markDrawn(@Param("lotteryId") long lotteryId, @Param("now") LocalDateTime now);

    /** 당첨 결제가 모두 끝난(WON 없음) 추첨을 COMPLETED로 */
    int completeFinishedLotteries();

    List<Long> findDueLotteryIds(@Param("now") LocalDateTime now);

    /** 취소하지 않은 응모 수 (일정 변경·취소 판단, 화면 표시) */
    int countEntries(@Param("lotteryId") long lotteryId);

    EntryRow findActiveEntry(@Param("memberId") long memberId, @Param("lotteryId") long lotteryId);

    EntryRow findEntry(@Param("entryId") long entryId);

    int insertEntry(NewEntry entry);

    int insertEntryGrades(@Param("entryId") long entryId, @Param("prices") List<Integer> prices);

    List<EntryGrade> findEntryGrades(@Param("entryIds") List<Long> entryIds);

    int cancelEntry(@Param("entryId") long entryId, @Param("memberId") long memberId);

    List<EntryRow> findAppliedEntries(@Param("lotteryId") long lotteryId);

    /** 추첨 취소 시 응모도 취소 */
    int cancelAppliedEntries(@Param("lotteryId") long lotteryId);

    int markWon(@Param("entryId") long entryId, @Param("payDeadlineAt") LocalDateTime payDeadlineAt,
                @Param("now") LocalDateTime now);

    /** 당첨되지 않은 나머지 응모를 낙첨으로 */
    int markLost(@Param("lotteryId") long lotteryId, @Param("now") LocalDateTime now);

    int updateEntryStatus(@Param("entryId") long entryId, @Param("from") String from, @Param("to") String to);

    List<PriceCount> findPriceCounts(@Param("layoutId") long layoutId);

    /** 판매된·잡힌 좌석 수. 0일 때만 추첨 판매로 바꿀 수 있다 */
    int countNonAvailableSeats(@Param("layoutId") long layoutId);

    /** [T-20] 진행 중(OPEN·PAYING)인 그룹 예매 수. 공유 잠금으로 읽어 동시에 좌석을 배정하는 그룹과 엇갈리지 않게 한다 */
    int countActiveGroupBookings(@Param("eventId") long eventId);

    /** 추첨 대상 빈 좌석을 seat_id 오름차순으로 잠근다 (회차 단위 한 번) */
    List<DrawSeat> lockAvailableSeats(@Param("layoutId") long layoutId);

    int insertWinSeats(@Param("lotteryId") long lotteryId, @Param("entryId") long entryId,
                       @Param("seatIds") List<Long> seatIds);

    int holdSeatsForWinner(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                           @Param("expiresAt") LocalDateTime expiresAt);

    int resetHoldExpiry(@Param("seatIds") List<Long> seatIds, @Param("memberId") long memberId,
                        @Param("expiresAt") LocalDateTime expiresAt);

    List<WinSeatRow> findActiveWinSeatsBySeats(@Param("seatIds") List<Long> seatIds);

    List<WinSeatRow> findWinSeatsByEntry(@Param("entryId") long entryId);

    List<WinSeatRow> lockActiveWinSeats(@Param("entryId") long entryId);

    int closeWinSeats(@Param("winSeatIds") List<Long> winSeatIds, @Param("to") String to);

    int setWinSeatReservation(@Param("winSeatIds") List<Long> winSeatIds, @Param("reservationId") long reservationId);

    List<WinSeatRow> findWinSeatsByReservation(@Param("reservationId") long reservationId);

    int countActiveWinSeats(@Param("entryId") long entryId);

    int countPaidWinSeats(@Param("entryId") long entryId);

    /** 공통 규칙 4: 아직 예매(PENDING)로 만들지 않은 당첨 좌석 */
    int countUnreservedWinSeats(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 결제 기한이 지난 당첨. 결제를 시작한 예매(PENDING)가 있으면 선점 만료 정리(T-06)가 맡으므로 뺀다 */
    List<Long> findForfeitDueEntryIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    List<MyEntryRow> findMine(@Param("memberId") long memberId, @Param("limit") int limit);

    List<WinSeatView> findWinSeatViews(@Param("entryIds") List<Long> entryIds);

    /** ownerMemberId가 null이면 전체 (관리자) */
    List<ManageRow> findManageRows(@Param("ownerMemberId") Long ownerMemberId, @Param("offset") int offset,
                                   @Param("size") int size);

    long countManageRows(@Param("ownerMemberId") Long ownerMemberId);

    ManageRow findManageRow(@Param("ticketingId") long ticketingId);

    Long findLayoutId(@Param("ticketingId") long ticketingId);

    /** 알림용: 응모(APPLIED) 회원 */
    List<Long> findAppliedMemberIds(@Param("lotteryId") long lotteryId);
}
