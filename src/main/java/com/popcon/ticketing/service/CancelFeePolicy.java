package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;

import java.time.LocalDateTime;

/**
 * [T-10] 취소 수수료. 예매 당일(자정까지)은 무료, 이후는 관람일까지 남은 기간에 따라 차등.
 * 취소 가능 기한(공연 시작 24시간 전) 판단은 이 규칙보다 먼저 한다.
 * TODO(확인 필요): 설계서 미결정 #3 — 남은 기간별 비율이 정해지지 않아 지금은 예매 다음 날부터 일정 비율
 *                 (Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY, 현재 0%)만 적용한다.
 */
public final class CancelFeePolicy {
    private CancelFeePolicy() {
    }

    public static int fee(int amount, LocalDateTime bookedAt, LocalDateTime showStartsAt, LocalDateTime now) {
        return amount * percent(bookedAt, now) / 100;
    }

    /** 지금 취소하면 붙는 수수료 비율(%). 화면이 취소 전에 환불 금액을 보여 줄 때 쓴다 (fee와 같은 계산) */
    public static int percent(LocalDateTime bookedAt, LocalDateTime now) {
        if (now.toLocalDate().equals(bookedAt.toLocalDate())) return 0;
        return Policy.CANCEL_FEE_PERCENT_AFTER_BOOKING_DAY;
    }
}
