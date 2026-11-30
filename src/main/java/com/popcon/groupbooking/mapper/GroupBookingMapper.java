package com.popcon.groupbooking.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [T-20] 그룹 예매 세션·참여자. 잠금 순서: (예매 행) → 그룹 행 → 회원 행(member_id 오름차순) → 좌석(seat_id 오름차순).
 * 좌석·예매 insert는 ticketing의 TicketingBookingMapper를 그대로 쓴다.
 */
@Mapper
public interface GroupBookingMapper {

    record GroupRow(long groupBookingId, long eventId, long leaderMemberId, String inviteCode, int maxMembers,
                    String status, LocalDateTime expiresAt, LocalDateTime createdAt, LocalDateTime closedAt) {}

    /** 화면용 머리글 (티켓팅 ID, 행사 제목) */
    /** roundNo: [P][T] 회차 번호 (회차가 없는 단일 공연이면 null) */
    record GroupHeader(long groupBookingId, long ticketingId, String eventTitle, Integer roundNo) {}

    /** 참여자. 방장 먼저, 그다음 참여 순서 */
    record MemberRow(long memberId, String nickname, String role, String status, Long seatId, String seatName,
                     Integer seatPrice, Long reservationId, String reservationStatus, String paymentStatus,
                     LocalDateTime joinedAt) {}

    /** 좌석 배정용으로 잠근 좌석. 붙어 있는지 보려고 위치를 같이 읽는다 */
    record GroupSeat(long seatId, String name, int gridColumn, int gridRow, String status, int price) {}

    /** group_booking insert 결과를 돌려받기 위한 파라미터 객체 */
    final class NewGroup {
        public Long groupBookingId;
        public final long eventId;
        public final long leaderMemberId;
        public final String inviteCode;
        public final int maxMembers;
        public final LocalDateTime expiresAt;

        public NewGroup(long eventId, long leaderMemberId, String inviteCode, int maxMembers, LocalDateTime expiresAt) {
            this.eventId = eventId;
            this.leaderMemberId = leaderMemberId;
            this.inviteCode = inviteCode;
            this.maxMembers = maxMembers;
            this.expiresAt = expiresAt;
        }
    }

    Long findTicketingIdByEvent(@Param("eventId") long eventId);

    /** 공통 규칙 6: 추첨 회차는 그룹 예매를 쓰지 않는다 */
    boolean isLotteryEvent(@Param("eventId") long eventId);

    int insertGroup(NewGroup group);

    int insertMember(@Param("groupBookingId") long groupBookingId, @Param("memberId") long memberId,
                     @Param("eventId") long eventId, @Param("role") String role);

    /** 나갔던(LEFT) 그룹에 다시 들어온다 */
    int rejoinMember(@Param("groupBookingId") long groupBookingId, @Param("memberId") long memberId,
                     @Param("now") LocalDateTime now);

    GroupRow findGroup(@Param("groupBookingId") long groupBookingId);

    GroupRow findGroupByInviteCode(@Param("inviteCode") String inviteCode);

    GroupRow lockGroup(@Param("groupBookingId") long groupBookingId);

    GroupHeader findHeader(@Param("groupBookingId") long groupBookingId);

    /** 공통 규칙 5: 회원이 이 회차에서 진행 중(JOINED/PAID)인 그룹 */
    Long findActiveGroupId(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 회원이 이 회차에서 마지막으로 참여한 그룹 (끝난 그룹 포함, 결과 화면용) */
    Long findLatestGroupId(@Param("memberId") long memberId, @Param("eventId") long eventId);

    List<MemberRow> findMembers(@Param("groupBookingId") long groupBookingId);

    String findMemberStatus(@Param("groupBookingId") long groupBookingId, @Param("memberId") long memberId);

    int countJoined(@Param("groupBookingId") long groupBookingId);

    int leaveMember(@Param("groupBookingId") long groupBookingId, @Param("memberId") long memberId);

    int assignSeat(@Param("groupBookingId") long groupBookingId, @Param("memberId") long memberId,
                   @Param("seatId") long seatId, @Param("reservationId") long reservationId);

    int updateGroupStatus(@Param("groupBookingId") long groupBookingId, @Param("from") String from,
                          @Param("to") String to, @Param("closedAt") LocalDateTime closedAt);

    /** ① 비관적 락: 배정할 좌석을 seat_id 오름차순으로 잠근다 */
    List<GroupSeat> lockGroupSeats(@Param("layoutId") long layoutId, @Param("seatIds") List<Long> seatIds);

    /** 그룹 참여자(JOINED/PAID)의 예매 ID, 오름차순 */
    List<Long> findReservationIds(@Param("groupBookingId") long groupBookingId);

    /** 진행 중 참여자를 FAILED로 (세션 실패·해산) */
    int failMembers(@Param("groupBookingId") long groupBookingId);

    Long findGroupIdByReservation(@Param("reservationId") long reservationId);

    int markPaid(@Param("groupBookingId") long groupBookingId, @Param("reservationId") long reservationId);

    /** 아직 결제하지 않은(JOINED) 참여자 수 */
    int countUnpaid(@Param("groupBookingId") long groupBookingId);

    /** 결제 실패로 그룹이 끝날 수 없으면 만료 시각을 당겨 스케줄러가 바로 정리하게 한다 */
    int pullExpiry(@Param("groupBookingId") long groupBookingId, @Param("now") LocalDateTime now);

    List<Long> findExpiredGroupIds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 공통 규칙 4: 좌석 배정 전(OPEN) 그룹 참여 자리. 배정 뒤에는 reservation_item으로 센다 */
    int countHoldingSlots(@Param("memberId") long memberId, @Param("eventId") long eventId);
}
