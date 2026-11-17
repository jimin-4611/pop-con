package com.popcon.mail.domain;

/** mail_outbox.mail_type 값 (DB 설계서 6-13). 알림 메일은 알림 유형 코드를 그대로 쓴다. */
public final class MailType {

    private MailType() {
    }

    /** [M-10] 가입 이메일 인증 */
    public static final String SIGNUP_VERIFY = "SIGNUP_VERIFY";
    /** [M-03] 비밀번호 재설정 */
    public static final String PASSWORD_RESET = "PASSWORD_RESET";
    /** [M-03] 아이디 찾기 */
    public static final String FIND_ID = "FIND_ID";
}
