package com.popcon.event.service;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * [C-05] 행사 조회수를 서버 메모리에 모아 둔다. 상세 조회마다 event 행을 UPDATE하면 인기 행사 한 행에
 * 쓰기 잠금이 몰리고 조회 요청마다 DB 커넥션을 더 오래 쥐므로, 여기에 세어 두고
 * {@link EventViewCountFlusher}가 몇 초에 한 번 행사별로 모아서 더한다.
 * 서버마다 따로 세고 DB에서 더하므로 (view_count = view_count + delta) 서버가 여러 대여도 합이 맞는다.
 * 서버가 갑자기 죽으면 아직 반영하지 않은 몇 초 분량의 조회수는 사라진다 (조회수는 정확한 값이 아닌 인기 지표).
 */
@Component
public class EventViewCounter {

    /** 행사별 아직 DB에 더하지 않은 조회수. 행사 수만큼만 생기므로 지우지 않는다 (지우는 순간의 +1을 잃지 않게) */
    private final ConcurrentHashMap<Long, LongAdder> pending = new ConcurrentHashMap<>();

    public void record(long eventId) {
        pending.computeIfAbsent(eventId, id -> new LongAdder()).increment();
    }

    /** 모아 둔 조회수를 꺼내고 0으로 되돌린다. 꺼내는 사이에 들어온 조회는 다음 번에 나온다 */
    public Map<Long, Long> drain() {
        Map<Long, Long> drained = new HashMap<>();
        pending.forEach((eventId, adder) -> {
            long delta = adder.sumThenReset();
            if (delta > 0) drained.put(eventId, delta);
        });
        return drained;
    }

    /** DB 반영에 실패한 만큼 되돌려 놓는다 (다음 주기에 다시 더한다) */
    public void restore(long eventId, long delta) {
        pending.computeIfAbsent(eventId, id -> new LongAdder()).add(delta);
    }
}
