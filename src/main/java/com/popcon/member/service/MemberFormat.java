package com.popcon.member.service;

import java.time.LocalDate;
import java.time.Period;
import java.util.regex.Pattern;

/**
 * [M-01][M-03][M-05] 아이디·이메일·생년월일 형식 규칙 한곳.
 * 가입(SignupForm 검증 어노테이션), 중복확인, 아이디 찾기, 이메일 변경이 같은 규칙과 같은 문구를 쓴다.
 */
public final class MemberFormat {

    /** DDL 주석: 영문·숫자 4~20자 */
    public static final String LOGIN_ID_REGEX = "^[A-Za-z0-9]{4,20}$";
    public static final String LOGIN_ID_REQUIRED_MESSAGE = "아이디를 입력하세요.";
    public static final String LOGIN_ID_MESSAGE = "아이디는 영문·숫자 4~20자입니다.";

    /** 골뱅이 앞뒤에 공백 없는 글자가 있고, 도메인에 점이 있어야 한다 */
    public static final String EMAIL_REGEX = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";
    public static final int EMAIL_MAX = 100;
    public static final String EMAIL_REQUIRED_MESSAGE = "이메일을 입력하세요.";
    public static final String EMAIL_MESSAGE = "이메일 형식이 아닙니다.";
    public static final String EMAIL_TOO_LONG_MESSAGE = "이메일은 100자 이내입니다.";

    /** "만 14세 이상 이용 동의" 약관과 맞춘 가입 가능 나이 */
    public static final int MIN_SIGNUP_AGE = 14;
    /**
     * 받을 수 있는 가장 이른 생년월일.
     * TODO(확인 필요): 설계서에 생년월일 하한이 없다. 입력 실수(1800년 등)를 막으려고 1900-01-01로 둔다
     */
    public static final LocalDate MIN_BIRTH_DATE = LocalDate.of(1900, 1, 1);
    public static final String BIRTH_DATE_MESSAGE = "생년월일을 확인하세요.";

    private static final Pattern LOGIN_ID = Pattern.compile(LOGIN_ID_REGEX);
    private static final Pattern EMAIL = Pattern.compile(EMAIL_REGEX);

    private MemberFormat() {
    }

    /** 아이디 형식 오류 문구. 맞으면 null (앞뒤 공백은 부르는 쪽에서 지운다) */
    public static String loginIdError(String loginId) {
        if (loginId == null || loginId.isBlank()) return LOGIN_ID_REQUIRED_MESSAGE;
        return LOGIN_ID.matcher(loginId).matches() ? null : LOGIN_ID_MESSAGE;
    }

    /** 이메일 형식 오류 문구. 맞으면 null. 길이를 먼저 본다 (100자 넘는 주소에 "형식이 아닙니다"라고 하지 않게) */
    public static String emailError(String email) {
        if (email == null || email.isBlank()) return EMAIL_REQUIRED_MESSAGE;
        if (email.length() > EMAIL_MAX) return EMAIL_TOO_LONG_MESSAGE;
        return EMAIL.matcher(email).matches() ? null : EMAIL_MESSAGE;
    }

    /** 생년월일 오류 문구. 맞으면 null. 미래 날짜, 1900년 이전, 만 14세 미만을 막는다 */
    public static String birthDateError(LocalDate birthDate, LocalDate today) {
        if (birthDate == null) return null; // 필수 여부는 @NotNull이 본다
        if (!birthDate.isBefore(today) || birthDate.isBefore(MIN_BIRTH_DATE)) return BIRTH_DATE_MESSAGE;
        if (Period.between(birthDate, today).getYears() < MIN_SIGNUP_AGE) {
            return "만 " + MIN_SIGNUP_AGE + "세 이상만 가입할 수 있습니다.";
        }
        return null;
    }
}
