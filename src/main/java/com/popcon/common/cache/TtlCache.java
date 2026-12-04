package com.popcon.common.cache;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * [공통] 서버 메모리에 잠깐 두는 조회 캐시 (TTL + 키별 한 번만 읽기).
 * <ul>
 *   <li>같은 키를 여러 요청이 동시에 찾으면 한 요청만 DB를 읽고, 나머지는 그 결과를 기다린다
 *       (만료 순간에 요청 수만큼 같은 쿼리가 몰리지 않게). 기다리는 요청은 DB 커넥션을 잡지 않는다.</li>
 *   <li>null 결과도 캐시한다 (없는 ID로 계속 조회하는 요청이 매번 DB까지 가지 않게).</li>
 *   <li>읽기가 실패하면 캐시하지 않는다. 같이 기다리던 요청은 같은 예외를 받고, 다음 요청이 다시 읽는다.</li>
 * </ul>
 * 서버마다 따로 가진다. 기준 데이터는 DB이므로 (공통 규칙 8) 짧게 낡아도 되는 조회 전용 값에만 쓴다.
 * 재고·좌석·매수 판정처럼 트랜잭션 안에서 정확해야 하는 값에는 쓰지 않는다.
 */
public final class TtlCache<K, V> {

    private final long ttlNanos;
    private final int maxEntries;
    private final LongSupplier nanoClock;
    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();

    /** @param maxEntries 넘으면 만료된 것부터, 그래도 넘으면 아무 항목이나 지운다 */
    public TtlCache(Duration ttl, int maxEntries) {
        this(ttl, maxEntries, System::nanoTime);
    }

    /** 테스트용: 시계를 바꿔 만료를 확인한다 (System.nanoTime처럼 단조 증가하는 나노초) */
    public TtlCache(Duration ttl, int maxEntries, LongSupplier nanoClock) {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("ttl은 0보다 커야 합니다.");
        if (maxEntries < 1) throw new IllegalArgumentException("maxEntries는 1 이상이어야 합니다.");
        this.ttlNanos = ttl.toNanos();
        this.maxEntries = maxEntries;
        this.nanoClock = nanoClock;
    }

    /** 캐시에 있으면 그 값, 없거나 만료됐으면 loader로 읽어 넣는다. loader는 키당 동시에 한 번만 실행된다 */
    public V get(K key, Function<? super K, ? extends V> loader) {
        long now = nanoClock.getAsLong();
        Entry<V> current = entries.get(key);
        if (current == null || current.isExpired(now)) {
            Entry<V> created = new Entry<>();
            current = entries.compute(key,
                    (k, existing) -> existing == null || existing.isExpired(now) ? created : existing);
            if (current == created) {
                return load(key, created, loader);
            }
        }
        return current.await();
    }

    public void invalidate(K key) {
        entries.remove(key);
    }

    public void clear() {
        entries.clear();
    }

    /** loader는 맵 잠금 밖에서 실행한다 (느린 DB 조회가 다른 키 조회를 막지 않게) */
    private V load(K key, Entry<V> created, Function<? super K, ? extends V> loader) {
        V value;
        try {
            value = loader.apply(key);
        } catch (Throwable e) {
            entries.remove(key, created);
            created.fail(e);
            throw e;
        }
        created.complete(value, nanoClock.getAsLong() + ttlNanos);
        if (entries.size() > maxEntries) {
            trim();
        }
        return value;
    }

    private void trim() {
        long now = nanoClock.getAsLong();
        entries.values().removeIf(entry -> entry.isExpired(now));
        var iterator = entries.values().iterator();
        while (entries.size() > maxEntries && iterator.hasNext()) {
            Entry<V> entry = iterator.next();
            // 읽는 중인 항목은 기다리는 요청이 있으니 두고, 다 읽은 것만 지운다
            if (entry.isLoaded()) iterator.remove();
        }
    }

    private static final class Entry<V> {
        private final CompletableFuture<V> value = new CompletableFuture<>();
        /** value가 끝나기 전에 쓴다 (isExpired는 끝난 뒤에만 읽는다) */
        private volatile long expiresAtNanos;

        void complete(V loaded, long expiresAt) {
            expiresAtNanos = expiresAt;
            value.complete(loaded);
        }

        void fail(Throwable e) {
            value.completeExceptionally(e);
        }

        boolean isLoaded() {
            return value.isDone();
        }

        /** 읽는 중이면 만료가 아니다 (뒤에 온 요청은 그 결과를 기다린다). nanoTime은 뺄셈으로 비교한다 */
        boolean isExpired(long now) {
            return value.isDone() && (value.isCompletedExceptionally() || now - expiresAtNanos >= 0);
        }

        V await() {
            try {
                return value.join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof RuntimeException runtime) throw runtime;
                if (e.getCause() instanceof Error error) throw error;
                throw e;
            }
        }
    }
}
