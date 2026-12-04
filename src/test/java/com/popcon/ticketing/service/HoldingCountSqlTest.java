package com.popcon.ticketing.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import com.popcon.common.MapperXml;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * [T-06] 공통 규칙 4: 선점이 한 문장으로 세는 보유 매수(TicketingBookingMapper.countOwnedSeats)는
 * HoldingCountService가 따로따로 세는 다섯 문장과 같은 규칙이어야 한다.
 * 한쪽만 고치면 선점과 그룹 예매·양도의 매수 제한이 달라지므로, 글자가 달라지면 이 테스트가 막는다.
 */
class HoldingCountSqlTest {
    private static final String BOOKING = "com.popcon.ticketing.mapper.TicketingBookingMapper.";
    private static final Map<String, Long> PARAMS = Map.of("memberId", 3L, "eventId", 7L);

    @Test
    void 한_문장_합계는_원래_다섯_문장을_그대로_더한다() throws Exception {
        MapperXml xml = MapperXml.load("mapper/ticketing/TicketingBookingMapper.xml",
                "mapper/groupbooking/GroupBookingMapper.xml", "mapper/lottery/LotteryMapper.xml",
                "mapper/waitlist/WaitlistMapper.xml");
        String[] parts = {
                BOOKING + "countActiveSeats",
                BOOKING + "countIncomingTransfers",
                "com.popcon.groupbooking.mapper.GroupBookingMapper.countHoldingSlots",
                "com.popcon.lottery.mapper.LotteryMapper.countUnreservedWinSeats",
                "com.popcon.waitlist.mapper.WaitlistMapper.countUnreservedOffers"};

        StringBuilder expected = new StringBuilder("SELECT");
        for (int i = 0; i < parts.length; i++) {
            expected.append(i == 0 ? "(" : "+(").append(compact(xml.sql(parts[i], PARAMS))).append(")");
        }

        assertThat(compact(xml.sql(BOOKING + "countOwnedSeats", PARAMS))).isEqualTo(expected.toString());
        // 자리마다 memberId, eventId 순서로 묶인다 (다섯 문장 × 2)
        assertThat(xml.bound(BOOKING + "countOwnedSeats", PARAMS).getParameterMappings())
                .extracting(mapping -> mapping.getProperty())
                .containsExactly("memberId", "eventId", "memberId", "eventId", "memberId", "eventId",
                        "memberId", "eventId", "memberId", "eventId");
    }

    /**
     * 보유 매수에 더하는 곳이 늘면(새 HoldingCountContributor, extraHoldingSeats를 구현한 새 판매 훅)
     * countOwnedSeats에도 같은 규칙을 더해야 한다. 늘어난 것을 놓치지 않게 지금 목록을 고정해 둔다.
     */
    @Test
    void 보유_매수에_더하는_곳은_한_문장_합계에_들어_있는_것뿐이다() throws Exception {
        assertThat(mainImplementations(HoldingCountContributor.class)).containsExactly(
                "com.popcon.groupbooking.service.GroupBookingHoldingCount",
                "com.popcon.ticketing.service.SaleHookHoldingContributor");

        Set<String> hooksWithHoldings = new TreeSet<>(mainImplementations(TicketingSaleHook.class, "extraHoldingSeats("));
        assertThat(hooksWithHoldings).containsExactly(
                "com.popcon.lottery.service.LotterySaleHook",
                "com.popcon.waitlist.service.WaitlistSaleHook");
    }

    /** 운영 코드(src/main/java)에서 이 인터페이스를 구현한 클래스 이름. 소스를 읽어 찾는다 (프로필·조건이 붙은 빈도 빠지지 않게) */
    private static Set<String> mainImplementations(Class<?> type) throws Exception {
        return mainImplementations(type, "");
    }

    /** 구현 클래스 중 소스에 mustContain이 들어 있는 것만 */
    private static Set<String> mainImplementations(Class<?> type, String mustContain) throws Exception {
        Path root = Path.of("src", "main", "java");
        Pattern implementing = Pattern.compile("\\bclass\\s+\\w+[^{]*\\bimplements\\b[^{]*\\b" + type.getSimpleName() + "\\b");
        Set<String> names = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (implementing.matcher(source).find() && source.contains(mustContain)) {
                    String relative = root.relativize(file).toString().replace('\\', '/');
                    names.add(relative.substring(0, relative.length() - ".java".length()).replace('/', '.'));
                }
            }
        }
        return names;
    }

    private static String compact(String sql) {
        return sql.replaceAll("\\s+", "");
    }
}
