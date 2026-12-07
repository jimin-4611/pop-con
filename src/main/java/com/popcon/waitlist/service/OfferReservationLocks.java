package com.popcon.waitlist.service;

import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.mapper.WaitlistMapper;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * [W-04][L-04] 구매권·당첨 좌석에 붙은 예매 잠금.
 * 결제 준비·선점 만료는 예매 → 좌석 순서로 잠그므로, 구매권·당첨 좌석을 다루는 쪽도 예매를 좌석보다 먼저 잠근다.
 */
public final class OfferReservationLocks {

    private OfferReservationLocks() {
    }

    /** 예매를 reservation_id 오름차순으로 잠그고 상태를 돌려준다. 좌석을 잠그기 전에 부른다 */
    public static Map<Long, String> lock(WaitlistMapper mapper, Collection<Long> reservationIds) {
        Map<Long, String> statuses = new LinkedHashMap<>();
        for (long id : sortedIds(reservationIds)) statuses.put(id, mapper.findReservationStatus(id));
        return statuses;
    }

    /** 이미 잠근 예매 중 진행 중(PENDING)인 첫 예매 */
    public static Long pending(Map<Long, String> locked) {
        return locked.entrySet().stream().filter(e -> "PENDING".equals(e.getValue()))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /**
     * 좌석·구매권을 잠근 뒤 다시 읽은 예매 중 진행 중(PENDING)인 것.
     * 미리 잠그지 못한 예매(먼저 읽은 뒤 동시 구매가 만든 예매)는 기다리지 않고 잠근다. 좌석을 쥔 채 기다리면
     * 그 예매의 결제 준비(예매 → 좌석)와 교착하므로, 다른 트랜잭션이 잡고 있으면 상태가 바뀐 것으로 보고 거절한다.
     */
    public static Long pendingAfterSeats(WaitlistMapper mapper, Collection<Long> reservationIds,
                                         Map<Long, String> locked, String changedMessage) {
        for (long id : sortedIds(reservationIds)) {
            String status = locked.containsKey(id) ? locked.get(id) : lockNowait(mapper, id, changedMessage);
            if ("PENDING".equals(status)) return id;
        }
        return null;
    }

    private static String lockNowait(WaitlistMapper mapper, long reservationId, String changedMessage) {
        try {
            return mapper.lockReservationStatusNowait(reservationId);
        } catch (PessimisticLockingFailureException e) {
            throw new BookingException(HttpStatus.CONFLICT, changedMessage);
        }
    }

    private static List<Long> sortedIds(Collection<Long> reservationIds) {
        return reservationIds.stream().filter(Objects::nonNull).distinct().sorted().toList();
    }
}
