package com.popcon.ticketing.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-09][T-10] 내 예매 내역과 취소·환불 요청 */
@Mapper
public interface MyReservationMapper {

    record ReservationRow(long reservationId, long eventId, long ticketingId, String eventTitle, String venue,
                          LocalDateTime showStartsAt, String status, int totalAmount, LocalDateTime createdAt,
                          Integer roundNo) {}

    record ItemRow(long reservationItemId, long reservationId, long seatId, String seatName, int unitPrice,
                   String status, Long ticketId, String ticketStatus, Boolean receivedByTransfer,
                   Long transferId, String transferStatus, String transferPartnerNickname,
                   LocalDateTime transferExpiresAt) {}

    record RefundRow(long refundId, long reservationId, String reason, int amount, int fee, String status,
                     LocalDateTime requestedAt) {}

    /** 취소할 좌석. seat_id 오름차순으로 잠근다 */
    record CancelItem(long reservationItemId, long seatId, int unitPrice, String status, Long ticketId,
                      String ticketStatus) {}

    long countMine(@Param("memberId") long memberId);

    List<ReservationRow> findMine(@Param("memberId") long memberId, @Param("offset") int offset,
                                  @Param("size") int size);

    /** 여러 예매의 좌석을 한 번에 (예매마다 따로 조회하지 않는다) */
    List<ItemRow> findItems(@Param("reservationIds") List<Long> reservationIds, @Param("memberId") long memberId);

    List<RefundRow> findRefunds(@Param("reservationIds") List<Long> reservationIds);

    ReservationRow findOne(@Param("reservationId") long reservationId);

    List<Long> findConfirmedItemIds(@Param("reservationId") long reservationId);

    List<CancelItem> lockItemsForCancel(@Param("reservationId") long reservationId,
                                        @Param("itemIds") List<Long> itemIds);

    int cancelItems(@Param("itemIds") List<Long> itemIds);

    /** 이 예매를 결제한 승인 결제. 직접 예매면 예매 결제, 양도로 받은 예매면 양도 결제 */
    Long findPaymentIdForReservation(@Param("reservationId") long reservationId);

    int insertRefund(@Param("paymentId") long paymentId, @Param("reason") String reason, @Param("amount") int amount,
                     @Param("fee") int fee, @Param("reservationId") Long reservationId,
                     @Param("transferId") Long transferId);
}
