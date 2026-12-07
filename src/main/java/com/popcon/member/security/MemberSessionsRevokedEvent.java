package com.popcon.member.security;

/**
 * [M-03][M-05][A-02] 이 회원의 세션 무효화 기준 시각을 새로 적었다 (비밀번호 재설정·변경, 탈퇴, 정지, 권한 변경).
 * 세션에 매이지 않고 오래 열려 있는 연결(알림 SSE 등)은 이 이벤트를 받아 닫는다.
 * 아직 유효한 세션의 화면은 다시 연결하고, 끊긴 세션은 다시 연결할 때 401을 받는다.
 */
public record MemberSessionsRevokedEvent(long memberId) {
}
