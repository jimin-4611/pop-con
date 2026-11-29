package com.popcon.funding.service;

/**
 * [F] 알림을 눌렀을 때 열 화면 경로 (React 화면 /popspot/ 의 tab 쿼리).
 * TODO(확인 필요): 알림 화면(N)이 경로 규칙을 정하면 맞출 것.
 */
final class FundingLinks {

    private FundingLinks() {
    }

    static String detail(long fundingId) {
        return "/popspot/?tab=funding&fundingId=" + fundingId;
    }

    static String myPledges() {
        return "/popspot/?tab=my-fundings";
    }

    static String partner() {
        return "/popspot/?tab=partner";
    }

    static String won(long amount) {
        return String.format("%,d원", amount);
    }
}
