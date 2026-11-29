package com.popcon.groupbooking.dto;

import java.time.LocalDateTime;
import java.util.List;

/** [T-20] 그룹 예매 API의 요청/응답. 다른 참여자의 회원 ID는 내려주지 않는다 (me로만 구분) */
public final class GroupBookingDtos {
    private GroupBookingDtos() {
    }

    /** 방장이 고른 좌석. 참여 순서(방장 먼저)대로 왼쪽 좌석부터 한 명씩 배정한다 */
    public record SeatSelectionRequest(List<Long> seatIds) {}

    /**
     * 참여자 한 명. status: JOINED(참여 중) / PAID(결제 완료) / LEFT(나감) / FAILED(세션 실패)
     */
    public record GroupMemberView(String nickname, String role, String status, Long seatId, String seatName,
                                  boolean paid, boolean me) {}

    /**
     * 내 좌석과 결제할 예매. 좌석 배정 전이면 null.
     * reservationStatus: PENDING / CONFIRMED / CANCELLED / EXPIRED, paymentStatus: 결제가 시작되지 않았으면 null
     */
    public record MySeat(long reservationId, long seatId, String seatName, int price, String reservationStatus,
                         String paymentStatus) {}

    /**
     * 그룹 방 화면. status: OPEN(모집·좌석 선택 중) / PAYING(결제 중) / COMPLETED / FAILED / CANCELLED
     * 시각은 서버 기준(Asia/Seoul). 화면은 expiresAt - serverNow로 남은 시간을 센다.
     * cancelDeadline이 지났으면 결제 전에 취소 불가 동의를 받는다 (T-10).
     */
    public record GroupView(long groupBookingId, long ticketingId, String eventTitle, String inviteCode, String status,
                            int maxMembers, int minMembers, LocalDateTime expiresAt, LocalDateTime serverNow,
                            boolean leader, String myStatus, List<GroupMemberView> members, MySeat mySeat,
                            LocalDateTime cancelDeadline, boolean paymentSkipAllowed) {}

    /** 초대 링크로 들어온 사람에게 보여 줄 요약 (참여 전). 초대 코드를 아는 사람만 본다 */
    public record InvitePreview(long ticketingId, String eventTitle, String leaderNickname, int memberCount,
                                int maxMembers, String status, LocalDateTime expiresAt, LocalDateTime serverNow,
                                boolean joined) {}
}
