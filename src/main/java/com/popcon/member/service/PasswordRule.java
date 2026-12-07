package com.popcon.member.service;

import java.nio.charset.StandardCharsets;

/**
 * [M-01][M-03][M-05] 비밀번호 규칙 한곳. 가입·재설정·변경이 같은 규칙을 쓴다.
 * 8~64자, 영문·숫자·특수문자 중 2종 이상 (기능설계서 5-1). 그리고 UTF-8 72바이트 이하.
 */
public final class PasswordRule {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    /** BCrypt는 72바이트까지만 받는다. 넘으면 해시를 만들 때 예외가 나서(500) 미리 막는다 */
    public static final int MAX_BYTES = 72;
    public static final String MESSAGE = "비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.";
    /** 가입 화면(SignupForm @Size)과 같은 문구 */
    public static final String LENGTH_MESSAGE = "비밀번호는 " + MIN_LENGTH + "~" + MAX_LENGTH + "자입니다.";
    public static final String TOO_LONG_MESSAGE =
            "비밀번호가 너무 길어요. 한글은 한 글자를 3바이트로 세어 " + MAX_BYTES + "바이트 이하로 입력하세요.";

    private PasswordRule() {
    }

    public static boolean isStrong(String password) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH
                || isTooManyBytes(password)) {
            return false;
        }
        int kinds = 0;
        if (password.matches(".*[A-Za-z].*")) kinds++;
        if (password.matches(".*[0-9].*")) kinds++;
        if (password.matches(".*[^A-Za-z0-9].*")) kinds++;
        return kinds >= 2;
    }

    /**
     * 규칙에 맞지 않을 때 보여 줄 문구.
     * 64자 초과는 글자 수, 바이트 초과는 바이트 안내를 준다 (종류 규칙 문구로는 이유를 알 수 없어서).
     */
    public static String messageFor(String password) {
        if (password != null && password.length() > MAX_LENGTH) return LENGTH_MESSAGE;
        return password != null && isTooManyBytes(password) ? TOO_LONG_MESSAGE : MESSAGE;
    }

    private static boolean isTooManyBytes(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
