package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-21] 정가 지정 양도. 잠금 순서: 양도 → 티켓 → 좌석별 예매 상세 → 예매 */
@Mapper
public interface TicketTransferMapper {

    record TransferRow(long transferId, long ticketId, long senderMemberId, long recipientMemberId, int price,
                       String status, LocalDateTime expiresAt, LocalDateTime acceptedAt) {}

    record Recipient(long memberId, String status, boolean emailVerified, String nickname) {}

    /** 양도할 티켓의 행사 정보 */
    record TicketEvent(long eventId, Long ownerMemberId, int maxPerMember, LocalDateTime showStartsAt,
                       LocalDateTime showEndsAt) {}

    record SenderItem(long reservationItemId, long reservationId, long layoutId, long seatId, int unitPrice,
                      String status) {}

    /** 받는 사람 화면·상태 조회용 */
    record TransferView(long transferId, long ticketId, String status, int price, LocalDateTime expiresAt,
                        long senderMemberId, String senderNickname, long recipientMemberId, String recipientNickname,
                        String eventTitle, String seatName, LocalDateTime showStartsAt, String paymentStatus,
                        Long newTicketId, Integer roundNo) {}

    final class NewTransfer {
        public Long transferId;
        public final long ticketId;
        public final long senderMemberId;
        public final long recipientMemberId;
        public final int price;
        public final LocalDateTime expiresAt;

        public NewTransfer(long ticketId, long senderMemberId, long recipientMemberId, int price, LocalDateTime expiresAt) {
            this.ticketId = ticketId;
            this.senderMemberId = senderMemberId;
            this.recipientMemberId = recipientMemberId;
            this.price = price;
            this.expiresAt = expiresAt;
        }
    }

    /** 받는 사람 예매·상세 insert 결과 ID */
    final class NewId {
        public Long id;
    }

    Recipient findRecipient(@Param("loginId") String loginId);

    TicketEvent findTicketEvent(@Param("eventId") long eventId);

    /** 구매가 (양도가는 항상 구매가) */
    Integer findUnitPrice(@Param("reservationItemId") long reservationItemId);

    int insertTransfer(NewTransfer transfer);

    TransferRow lockTransfer(@Param("transferId") long transferId);

    TransferRow lockTransferSkipLocked(@Param("transferId") long transferId);

    int updateStatus(@Param("transferId") long transferId, @Param("from") String from, @Param("to") String to,
                     @Param("now") LocalDateTime now);

    /** 결제 서버까지 못 간 수락(PAYING)을 수락 대기로 되돌린다. 그 사이 다시 수락했으면(accepted_at 갱신) 0 */
    int revertStaleAccept(@Param("transferId") long transferId, @Param("staleBefore") LocalDateTime staleBefore);

    int complete(@Param("transferId") long transferId, @Param("newReservationId") long newReservationId,
                 @Param("newTicketId") long newTicketId, @Param("now") LocalDateTime now);

    /** 잠그기 전에 예매 ID만 읽는다 (잠금 순서: 예매 → 상세) */
    Long findItemReservationId(@Param("reservationItemId") long reservationItemId);

    /** 같은 양도에 같은 사유의 환불이 이미 있는지 (결제 결과 메시지가 다시 와도 한 번만 환불) */
    int countRefunds(@Param("transferId") long transferId, @Param("reason") String reason);

    SenderItem lockSenderItem(@Param("reservationItemId") long reservationItemId);

    int cancelItem(@Param("reservationItemId") long reservationItemId);

    int countConfirmedItems(@Param("reservationId") long reservationId);

    int insertConfirmedReservation(@Param("holder") NewId holder, @Param("memberId") long memberId,
                                   @Param("eventId") long eventId, @Param("amount") int amount);

    int insertConfirmedItem(@Param("holder") NewId holder, @Param("reservationId") long reservationId,
                            @Param("eventId") long eventId, @Param("layoutId") long layoutId,
                            @Param("seatId") long seatId, @Param("unitPrice") int unitPrice);

    /** 예매 결제 또는 양도 결제의 결제 ID */
    Long findPaymentId(@Param("orderType") String orderType, @Param("orderId") long orderId);

    String findPaymentStatus(@Param("orderType") String orderType, @Param("orderId") long orderId);

    TransferView findView(@Param("transferId") long transferId);

    List<TransferView> findIncoming(@Param("memberId") long memberId);

    /**
     * 기한이 지난 양도. 수락 대기는 바로, 결제 중은 결제가 없거나 실패한 경우만
     * (결제 결과가 불명확하거나 승인됐으면 결제 결과 메시지를 기다린다)
     */
    List<Long> findExpired(@Param("now") LocalDateTime now, @Param("staleBefore") LocalDateTime staleBefore,
                           @Param("limit") int limit);
}
