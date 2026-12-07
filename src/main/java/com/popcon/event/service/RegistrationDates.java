package com.popcon.event.service;

import com.popcon.common.constant.Policy;

import java.time.LocalDate;

/**
 * [P] 관계자 행사 등록(지정석·일반예매)의 날짜 범위 검사.
 * 행사 기간·판매 기간·회차 날짜는 오늘에서 앞뒤 Policy.REGISTRATION_DATE_RANGE_YEARS년 안이어야 한다.
 * DB가 받지 못하는 연도(음수, 10000년 이상)를 저장 전에 400으로 돌려보내고, 0001년 같은 값도 막는다.
 */
public final class RegistrationDates {

    private RegistrationDates() {
    }

    /** 하나라도 범위를 벗어나면 IllegalArgumentException (화면에 그대로 보여 줄 문구) */
    public static void requireInRange(LocalDate today, LocalDate... dates) {
        LocalDate earliest = today.minusYears(Policy.REGISTRATION_DATE_RANGE_YEARS);
        LocalDate latest = today.plusYears(Policy.REGISTRATION_DATE_RANGE_YEARS);
        for (LocalDate date : dates) {
            if (date.isBefore(earliest) || date.isAfter(latest)) {
                throw new IllegalArgumentException("행사 기간과 판매 기간은 오늘부터 앞뒤 "
                        + Policy.REGISTRATION_DATE_RANGE_YEARS + "년 안에서 입력해 주세요.");
            }
        }
    }
}
