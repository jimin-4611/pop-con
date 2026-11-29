package com.popcon.groupbooking.service;

import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupSeat;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** [T-20] 붙은 좌석 판정·배정 순서·초대 코드 */
class GroupSeatRulesTest {

    private static GroupSeat seat(long id, int column, int row) {
        return new GroupSeat(id, "S" + id, column, row, "AVAILABLE", 10000);
    }

    @Test
    void 같은_줄에_열이_이어지면_붙은_좌석이다() {
        assertThat(GroupSeatRules.isAdjacentRow(List.of(seat(3, 5, 2), seat(1, 3, 2), seat(2, 4, 2)))).isTrue();
    }

    @Test
    void 줄이_다르거나_열이_비면_붙은_좌석이_아니다() {
        assertThat(GroupSeatRules.isAdjacentRow(List.of(seat(1, 3, 2), seat(2, 4, 3)))).isFalse();
        assertThat(GroupSeatRules.isAdjacentRow(List.of(seat(1, 3, 2), seat(2, 5, 2)))).isFalse();
        assertThat(GroupSeatRules.isAdjacentRow(List.of())).isFalse();
    }

    @Test
    void 배정은_왼쪽_좌석부터() {
        assertThat(GroupSeatRules.leftToRight(List.of(seat(9, 7, 1), seat(4, 5, 1), seat(5, 6, 1)))
                .stream().map(GroupSeat::seatId).toList()).containsExactly(4L, 5L, 9L);
    }

    @Test
    void 초대_코드는_12자이고_겹치지_않는다() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            String code = GroupSeatRules.newInviteCode();
            assertThat(GroupSeatRules.looksLikeInviteCode(code)).isTrue();
            codes.add(code);
        }
        assertThat(codes).hasSize(1000);
        assertThat(GroupSeatRules.looksLikeInviteCode("ABCDEFGHJKM0")).isFalse();
        assertThat(GroupSeatRules.looksLikeInviteCode("abc")).isFalse();
        assertThat(GroupSeatRules.looksLikeInviteCode(null)).isFalse();
    }
}
