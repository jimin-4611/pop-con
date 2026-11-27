package com.popcon.payment.pg;

/**
 * [T-07][T-10] PG 테스트 승인·조회·취소. popcon.pg.provider로 구현을 고른다 (mock: 모의 PG, toss: 토스페이먼츠 테스트 모드).
 * 네트워크 오류·시간 초과는 예외 그대로 던져 호출한 쪽이 결과 불명확(UNKNOWN) 또는 재시도로 처리한다.
 */
public interface PgClient {
    /**
     * APPROVED: 승인됨 / DECLINED: 거절·만료 / PROCESSING: PG가 아직 처리 중 /
     * AUTHORIZED: 고객 인증은 끝났고 승인 API 호출을 기다리는 중 / NOT_FOUND: PG에 주문이 없음
     */
    enum Status { APPROVED, DECLINED, PROCESSING, AUTHORIZED, NOT_FOUND }

    /** tid: payment.pg_tid에 남길 거래 ID / paymentKey: 토스 결제 키 (모의 PG는 null) / orderKey: PG가 돌려준 주문번호 */
    record PgResult(Status status, String tid, String paymentKey, String message, String orderKey) {}

    /** 화면에 알려 줄 PG 종류. MOCK이면 결제창 없이 바로 승인을 요청한다 */
    String provider();

    /** 결제창을 여는 데 쓰는 클라이언트 키. 결제창이 없는 PG는 null */
    String clientKey();

    /** 결제창 인증 뒤 받은 paymentKey가 있어야 승인할 수 있는지 */
    default boolean requiresPaymentKey() {
        return clientKey() != null;
    }

    /** 같은 주문 키로 다시 불러도 PG는 결제를 한 번만 승인한다 */
    PgResult confirm(String orderKey, String paymentKey, int amount);

    /** 결제 서버가 승인 응답을 저장하지 못한 경우 PG에 결과를 다시 물어본다. paymentKey를 알면 그것으로 조회한다 */
    PgResult inquire(String orderKey, String paymentKey);

    /**
     * [T-10] 부분 취소(환불). 같은 cancelKey로 다시 불러도 PG는 한 번만 취소한다.
     * @return PG 취소 거래 ID. 거절되면 예외 (호출한 쪽이 재시도 대상으로 남긴다)
     */
    String cancel(String orderKey, String paymentKey, String cancelKey, int amount);
}
