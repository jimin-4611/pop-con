package com.popcon.groupbooking.service;

import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupSeat;

import java.security.SecureRandom;
import java.util.Comparator;
import java.util.List;

/** [T-20] 그룹 예매의 순수 규칙: 붙은 좌석 판정, 좌석 배정 순서, 초대 코드 */
final class GroupSeatRules {
    /** 헷갈리는 글자(0/O, 1/I/L)를 뺀 31자 */
    private static final char[] CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
    static final int INVITE_CODE_LENGTH = 12;
    private static final SecureRandom RANDOM = new SecureRandom();

    private GroupSeatRules() {
    }

    /**
     * 같은 행에서 열이 빈틈없이 이어진 좌석인지.
     * TODO(확인 필요): 통로를 사이에 둔 좌석(열 번호가 건너뛰는 경우)도 붙은 좌석으로 볼지. 지금은 열이 연속이어야 한다.
     */
    static boolean isAdjacentRow(List<GroupSeat> seats) {
        if (seats.isEmpty()) return false;
        int row = seats.get(0).gridRow();
        if (seats.stream().anyMatch(seat -> seat.gridRow() != row)) return false;
        List<Integer> columns = seats.stream().map(GroupSeat::gridColumn).sorted().toList();
        for (int i = 1; i < columns.size(); i++) {
            if (columns.get(i) != columns.get(i - 1) + 1) return false;
        }
        return true;
    }

    /**
     * 배정 순서: 왼쪽 좌석부터, 참여 순서(방장 먼저)대로 한 명씩.
     * TODO(확인 필요): 방장이 사람마다 좌석을 직접 정하게 할지. 지금은 순서대로 자동 배정한다.
     */
    static List<GroupSeat> leftToRight(List<GroupSeat> seats) {
        return seats.stream().sorted(Comparator.comparingInt(GroupSeat::gridColumn)).toList();
    }

    static String newInviteCode() {
        char[] code = new char[INVITE_CODE_LENGTH];
        for (int i = 0; i < code.length; i++) code[i] = CODE_CHARS[RANDOM.nextInt(CODE_CHARS.length)];
        return new String(code);
    }

    /** 초대 코드 모양만 본다 (DB 조회 전에 거른다) */
    static boolean looksLikeInviteCode(String code) {
        if (code == null || code.length() != INVITE_CODE_LENGTH) return false;
        for (char c : code.toCharArray()) {
            if (new String(CODE_CHARS).indexOf(c) < 0) return false;
        }
        return true;
    }
}
