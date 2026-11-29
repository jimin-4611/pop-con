package com.popcon.member.service;

/**
 * [M-01][M-03][M-05] 비밀번호 규칙 한곳. 가입·재설정·변경이 같은 규칙을 쓴다.
 * 8~64자, 영문·숫자·특수문자 중 2종 이상 (기능설계서 5-1).
 */
public final class PasswordRule {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_LENGTH = 64;
    public static final String MESSAGE = "비밀번호는 8자 이상, 영문·숫자·특수문자 중 2종 이상이어야 합니다.";

    private PasswordRule() {
    }

    public static boolean isStrong(String password) {
        if (password == null || password.length() < MIN_LENGTH || password.length() > MAX_LENGTH) {
            return false;
        }
        int kinds = 0;
        if (password.matches(".*[A-Za-z].*")) kinds++;
        if (password.matches(".*[0-9].*")) kinds++;
        if (password.matches(".*[^A-Za-z0-9].*")) kinds++;
        return kinds >= 2;
    }
}
