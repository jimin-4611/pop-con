package com.popcon.payment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [T-07][T-21][F][B-04][P] 주문(예매·양도·펀딩 후원·숙소 예약·입장권) 확인과 결제 승인 기록 */
@Mapper
public interface PaymentMapper {

    record OrderRow(long orderId, long memberId, String status, int totalAmount, LocalDateTime createdAt) {}

    record TransferRow(long transferId, long recipientMemberId, int price, String status, LocalDateTime expiresAt,
                       LocalDateTime createdAt) {}

    /**
     * [F][B-04][P] 수량을 잡아 둔 주문 (펀딩 후원·숙소 예약·입장권 선점).
     * pending: 결제 대기 상태인지 / amount: 주문에 저장된 금액 / recomputedAmount: 상세 행으로 다시 계산한 금액 /
     * saleOpen: 지금 결제를 받아도 되는지 (펀딩은 모집 중일 때만)
     */
    record HeldOrderRow(long orderId, long memberId, String status, boolean pending, int amount, int recomputedAmount,
                        LocalDateTime expiresAt, boolean saleOpen, LocalDateTime createdAt) {}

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

    /** [F] 후원 행만 잠근다 (펀딩 행은 잠그지 않고 읽기만 해서 메인 앱의 펀딩 → 후원 잠금 순서와 겹치지 않는다) */
    HeldOrderRow lockFundingPledge(@Param("orderId") long orderId, @Param("now") LocalDateTime now);

    /** [B-04] 금액은 예약 상세(1박 가격 × 객실 수) 합계로 다시 계산한다 */
    HeldOrderRow lockStayReservation(@Param("orderId") long orderId);

    /** [P] 금액은 매수 × 구매 당시 1매 가격 */
    HeldOrderRow lockEntryHold(@Param("orderId") long orderId);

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

    /** 늦게 온 승인을 처리하는 동안 같은 결제의 다른 처리와 겹치지 않게 결제 행을 잠그고 상태를 읽는다 */
    String lockPaymentStatus(@Param("paymentId") long paymentId);

    /** 실패로 닫은 결제가 PG에서 승인된 경우 환불(PG 취소)에 쓸 승인 거래 ID를 남긴다. 상태는 FAILED 그대로 */
    int recordLateApprovalTid(@Param("paymentId") long paymentId, @Param("pgTid") String pgTid);

    /**
     * 재확인할 결과 불명확 결제 (REQUESTED·UNKNOWN). 수정 시각이 before 이전이고 요청 시각이 giveUpBefore 뒤인 것,
     * 오래 손대지 않은 것부터
     */
    List<PaymentRow> findUnresolved(@Param("before") LocalDateTime before, @Param("giveUpBefore") LocalDateTime giveUpBefore,
                                    @Param("limit") int limit);

    /**
     * 요청 시각이 giveUpBefore 이전인데 아직 결과 불명확이고, 수정 시각이 요청 시각 + maxUnresolvedSeconds 전인 결제
     * (= 자동 재확인을 멈췄다고 아직 알리지 않은 건)
     */
    List<PaymentRow> findExpiredUnresolved(@Param("giveUpBefore") LocalDateTime giveUpBefore,
                                           @Param("maxUnresolvedSeconds") long maxUnresolvedSeconds,
                                           @Param("limit") int limit);

    /** 결과 불명확 결제의 수정 시각만 지금으로 올린다 (요청 시각 + maxUnresolvedSeconds 전까지만) */
    int touchUnresolved(@Param("paymentId") long paymentId, @Param("maxUnresolvedSeconds") long maxUnresolvedSeconds);

    /** 자동 재확인을 멈췄다고 알린 결제: 수정 시각을 요청 시각 + maxUnresolvedSeconds 이후로 둬 다시 고르지 않게 한다 */
    int markGivenUp(@Param("paymentId") long paymentId, @Param("maxUnresolvedSeconds") long maxUnresolvedSeconds);
}
