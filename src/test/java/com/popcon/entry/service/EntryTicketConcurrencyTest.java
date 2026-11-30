package com.popcon.entry.service;

import com.popcon.entry.dto.EntryInserts.NewEntryHold;
import com.popcon.entry.dto.EntryRows.ExpiredHold;
import com.popcon.entry.dto.EntryRows.Hold;
import com.popcon.entry.dto.EntryRows.SaleTarget;
import com.popcon.entry.dto.EntryRows.TicketTypeRow;
import com.popcon.entry.mapper.EntryTicketMapper;
import com.popcon.event.mapper.EventMapper;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * [P] 동시성 (AGENTS.md 4장): 재고 30장에 서로 다른 회원 100명이 동시에 1장씩 선점 → 정확히 30건만 성공.
 * DB 없이 서비스 흐름만 본다. 조건부 UPDATE(increaseHeld)의 원자성은 MySQL 행 잠금이 보장하는데,
 * 여기서는 가짜 Mapper가 같은 조건식을 synchronized로 흉내 낸다. 실제 DB 검증은 EntryTicketDbConcurrencyIntegrationTest.
 */
class EntryTicketConcurrencyTest {

    private static final int REQUESTS = 100;
    private static final int STOCK = 30;

    @Test
    @Timeout(30)
    void 재고_30장에_동시_선점_100건이면_정확히_30건만_성공한다() throws Exception {
        FakeStockMapper mapper = new FakeStockMapper(STOCK);
        EntryTicketService service = new EntryTicketService(mapper, mock(EventMapper.class),
                mock(NotificationService.class), mock(OrderPaymentLedger.class), Clock.system(ZoneId.of("Asia/Seoul")),
                EntryTicketServiceTest.allowAllHolds());

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger soldOut = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            long memberId = 1000L + i;
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    service.hold(memberId, 1L, 1);
                    success.incrementAndGet();
                } catch (EntryException e) {
                    soldOut.incrementAndGet();
                }
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) f.get();
        pool.shutdown();

        assertThat(success.get()).isEqualTo(STOCK);
        assertThat(soldOut.get()).isEqualTo(REQUESTS - STOCK);
        assertThat(mapper.held.get()).isEqualTo(STOCK);
        assertThat(mapper.inserted.get()).isEqualTo(STOCK);
    }

    /** total_qty = stock 인 권종 하나. increaseHeld는 SQL과 같은 조건식을 한 번에 검사·반영한다 */
    static class FakeStockMapper implements EntryTicketMapper {
        final int total;
        final AtomicInteger held = new AtomicInteger();
        final AtomicInteger inserted = new AtomicInteger();
        final AtomicLong ids = new AtomicLong();

        FakeStockMapper(int total) {
            this.total = total;
        }

        @Override
        public synchronized int increaseHeld(long ticketTypeId, int qty) {
            if (held.get() + qty > total) return 0;
            held.addAndGet(qty);
            return 1;
        }

        @Override
        public SaleTarget findSaleTarget(long ticketTypeId) {
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
            return new SaleTarget(ticketTypeId, 10L, null, "일반", 0, 4, "ON_SALE", null, null, "테스트 팝업",
                    "APPROVED", "ENTRY", null, now.minusDays(1), now.plusDays(1), null, null);
        }

        @Override
        public Boolean lockMemberEmailVerified(long memberId) {
            return true;
        }

        @Override
        public int sumOwnedQty(long memberId, long eventId, Long scheduleId, LocalDateTime now) {
            return 0;
        }

        @Override
        public int insertHold(NewEntryHold hold) {
            hold.setHoldId(ids.incrementAndGet());
            inserted.incrementAndGet();
            return 1;
        }

        @Override public List<TicketTypeRow> findTypesByEvent(long eventId) { throw new UnsupportedOperationException(); }
        @Override public int moveHeldToSold(long ticketTypeId, int qty) { throw new UnsupportedOperationException(); }
        @Override public int decreaseHeld(long ticketTypeId, int qty) { throw new UnsupportedOperationException(); }
        @Override public Hold findHold(long holdId) { throw new UnsupportedOperationException(); }
        @Override public Hold lockHold(long holdId) { throw new UnsupportedOperationException(); }
        @Override public int markHoldPaid(long holdId, LocalDateTime now) { throw new UnsupportedOperationException(); }
        @Override public int confirmHold(long holdId, long memberId, LocalDateTime now) { throw new UnsupportedOperationException(); }
        @Override public int releaseHold(long holdId, long memberId, LocalDateTime now) { throw new UnsupportedOperationException(); }
        @Override public int cancelConfirmed(long holdId, long memberId, LocalDateTime now) { throw new UnsupportedOperationException(); }
        @Override public int returnSold(long ticketTypeId, int qty) { throw new UnsupportedOperationException(); }
        @Override public int expireHold(long holdId, LocalDateTime now) { throw new UnsupportedOperationException(); }
        @Override public List<ExpiredHold> findExpiredHolds(LocalDateTime now, int limit) { throw new UnsupportedOperationException(); }
        @Override public List<Hold> findMyHolds(long memberId, int limit) { throw new UnsupportedOperationException(); }
    }
}
