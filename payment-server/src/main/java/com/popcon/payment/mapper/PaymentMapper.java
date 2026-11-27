package com.popcon.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-07][T-21] 주문(예매·양도) 확인과 결제 승인 기록 */
@Mapper
public interface PaymentMapper {

    record OrderRow(long orderId, long memberId, String status, int totalAmount, LocalDateTime createdAt) {}

    record TransferRow(long transferId, long recipientMemberId, int price, String status, LocalDateTime expiresAt,
                       LocalDateTime createdAt) {}

    /**
     * pgTid: PG 거래 ID (토스는 paymentKey, 승인 요청 때 먼저 남긴다) /
     * orderCreatedAt: 주문(예매·양도) 생성 시각. PG 주문 키를 만드는 데 쓴다
     */
    record PaymentRow(long paymentId, String orderType, long orderId, long memberId, int amount, String status,
                      String pgTid, LocalDateTime orderCreatedAt) {}

    /** 같은 주문의 결제 시작과 메인 앱의 선점 만료 정리가 겹치지 않게 예매 행을 잠근다 */
    OrderRow lockOrder(@Param("orderId") long orderId);

    /** [T-21] 양도 결제 시작과 메인 앱의 양도 만료·철회가 겹치지 않게 양도 행을 잠근다 */
    TransferRow lockTransfer(@Param("transferId") long transferId);

    /** 금액은 화면 값이 아니라 예매 상세(구매 당시 좌석 가격)로 다시 계산한다 */
    int sumPendingItemAmount(@Param("orderId") long orderId);

    int countPendingItems(@Param("orderId") long orderId);

    /** 아직 유효한 선점 좌석 수 */
    int countValidHolds(@Param("orderId") long orderId, @Param("memberId") long memberId,
                        @Param("now") LocalDateTime now);

    PaymentRow findPayment(@Param("orderType") String orderType, @Param("orderId") long orderId);

    PaymentRow findPaymentById(@Param("paymentId") long paymentId);

    /** 주문당 1건 (uk_payment_order). 주문 행을 잠근 뒤 없을 때만 넣는다 */
    int insertPayment(@Param("orderType") String orderType, @Param("orderId") long orderId,
                      @Param("memberId") long memberId, @Param("amount") int amount, @Param("pgTid") String pgTid);

    /** REQUESTED·UNKNOWN일 때만 결과를 확정한다. 동시에 두 경로(응답·재확인)가 와도 한쪽만 1을 받는다 */
    int completePayment(@Param("paymentId") long paymentId, @Param("status") String status,
                        @Param("pgTid") String pgTid, @Param("failReason") String failReason);

    int markUnknown(@Param("paymentId") long paymentId);

    List<PaymentRow> findUnresolved(@Param("before") LocalDateTime before, @Param("limit") int limit);
}
