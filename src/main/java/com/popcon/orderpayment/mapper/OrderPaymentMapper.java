package com.popcon.orderpayment.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** [F][B-04][B-05][P] 펀딩 후원·숙소 예약·입장권의 결제 기록(payment) 조회와 환불 요청(payment_refund) */
@Mapper
public interface OrderPaymentMapper {

    /** 결제 상태 (REQUESTED / UNKNOWN / APPROVED / FAILED). 결제 기록이 없으면 null */
    String findPaymentStatus(@Param("orderType") String orderType, @Param("orderId") long orderId);

    /**
     * 주문 행을 잠근 뒤 부르는 잠금 읽기 (FOR SHARE). 결제 서버는 주문 행을 잠그고 결제 기록을 넣으므로
     * 이 읽기는 그 커밋이 끝난 최신 값을 본다 (트랜잭션의 읽기 시점과 관계없이).
     */
    String lockPaymentStatus(@Param("orderType") String orderType, @Param("orderId") long orderId);

    /**
     * 승인된 결제를 전액 환불 요청으로 남긴다. 이미 환불 요청이 있는 결제는 건너뛴다 (같은 취소·메시지가 다시 와도 한 번).
     * @return 남긴 환불 요청 수
     */
    int insertFullRefunds(@Param("orderType") String orderType, @Param("orderIds") List<Long> orderIds,
                          @Param("reason") String reason);
}
