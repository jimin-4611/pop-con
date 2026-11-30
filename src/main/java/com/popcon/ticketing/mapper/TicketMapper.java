package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-16] 모바일 티켓 발급·조회·검표 */
@Mapper
public interface TicketMapper {

    record TicketRow(long ticketId, long reservationItemId, long memberId, long eventId, long seatId,
                     String status, String qrSecret, boolean receivedByTransfer) {}

    /** 발급 대상: 확정된 좌석별 예매 상세 */
    record IssueTarget(long reservationItemId, long memberId, long eventId, long seatId) {}

    record NewTicket(long reservationItemId, long memberId, long eventId, long seatId, String qrSecret,
                     boolean receivedByTransfer) {}

    /** QR 화면용 */
    record TicketView(long ticketId, String status, long memberId, String eventTitle, String venue,
                      String seatName, LocalDateTime showStartsAt, LocalDateTime usedAt, Integer roundNo) {}

    /** 검표 화면용 행사 정보. 관계자 소유 확인과 검표 시간 판단 */
    record CheckinEvent(long ticketingId, long eventId, String title, Long ownerMemberId,
                        LocalDateTime showStartsAt, LocalDateTime showEndsAt, int issued, int used) {}

    record CheckedTicket(long ticketId, long eventId, String status, String seatName, String holderNickname,
                         LocalDateTime usedAt) {}

    List<IssueTarget> findIssueTargets(@Param("reservationId") long reservationId);

    int insertTickets(@Param("tickets") List<NewTicket> tickets);

    /** 한 장 발급 후 ID를 돌려받는다 (양도 성사 시) */
    int insertTicket(@Param("ticket") NewTicketHolder ticket);

    TicketRow lockTicket(@Param("ticketId") long ticketId);

    TicketRow findTicket(@Param("ticketId") long ticketId);

    int updateStatus(@Param("ticketId") long ticketId, @Param("from") String from, @Param("to") String to);

    /** [T-10] 취소한 좌석의 티켓 무효. 사용 가능(ISSUED)한 것만 */
    int voidByItems(@Param("itemIds") List<Long> itemIds);

    TicketView findView(@Param("ticketId") long ticketId);

    CheckinEvent findCheckinEvent(@Param("ticketingId") long ticketingId);

    /** 입장 처리. 조건부 UPDATE라 같은 QR이 동시에 두 번 찍혀도 한 번만 1을 받는다 */
    int markUsed(@Param("ticketId") long ticketId, @Param("eventId") long eventId,
                 @Param("checkerId") long checkerId, @Param("now") LocalDateTime now);

    CheckedTicket findChecked(@Param("ticketId") long ticketId);

    /** insert 결과 ID를 받기 위한 파라미터 객체 */
    final class NewTicketHolder {
        public Long ticketId;
        public final NewTicket value;

        public NewTicketHolder(NewTicket value) {
            this.value = value;
        }
    }
}
