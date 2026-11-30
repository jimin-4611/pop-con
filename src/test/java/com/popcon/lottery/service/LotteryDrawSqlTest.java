package com.popcon.lottery.service;

import com.popcon.common.MapperXml;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** [L-03] 추첨 대상: 응모 뒤 정지·탈퇴한 회원은 뽑지 않는다 (대기열 배정 findWaitingQueue와 같은 기준) */
class LotteryDrawSqlTest {

    @Test
    void 추첨_대상은_ACTIVE_회원의_응모만() throws Exception {
        String sql = MapperXml.load("mapper/lottery/LotteryMapper.xml")
                .sql("com.popcon.lottery.mapper.LotteryMapper.findAppliedEntries", Map.of("lotteryId", 1L));

        assertThat(sql).contains("status = 'APPLIED'").contains("m.status = 'ACTIVE'");
    }
}
