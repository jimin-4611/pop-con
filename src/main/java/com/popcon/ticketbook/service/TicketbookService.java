package com.popcon.ticketbook.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.popcon.common.constant.Policy;
import com.popcon.ticketbook.dto.TicketbookDtos.Entry;
import com.popcon.ticketbook.dto.TicketbookDtos.EntryStatus;
import com.popcon.ticketbook.dto.TicketbookDtos.RecapStats;
import com.popcon.ticketbook.dto.TicketbookDtos.RecordRequest;
import com.popcon.ticketbook.dto.TicketbookDtos.TicketbookPage;
import com.popcon.ticketbook.mapper.TicketbookMapper;
import com.popcon.ticketbook.mapper.TicketbookMapper.EntryRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.RecapCacheRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.RecordRow;
import com.popcon.ticketbook.mapper.TicketbookMapper.TicketRef;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [H-01] 티켓북, [H-02] 관람 메모·별점, [H-04] 연말 결산.
 * <ul>
 *   <li>티켓북은 회원이 가진 확정 티켓(ticket ISSUED / TRANSFERRING / USED)을 행사별로 묶는다</li>
 *   <li>메모·별점은 viewing_record(source = TICKET)에 행사당 1건. ticket_id는 그 행사의 대표 티켓</li>
 *   <li>결산은 본 행사(입장했거나 공연이 끝난 것)로 계산하고 yearly_recap에 캐시한다</li>
 * </ul>
 * 모든 조회·수정은 로그인한 본인(memberId) 기준이다.
 * TODO(확인 필요): 기능 ID(H-01 티켓북, H-02 관람 기록, H-04 결산)는 화면 목록에서 짐작했다. 설계서와 맞출 것.
 * TODO(확인 필요): 티켓 없이 직접 추가하는 관람 기록(source = MANUAL)과 결산 공유 링크(share_token)는 아직 없다.
 */
@Service
public class TicketbookService {

    private static final Logger log = LoggerFactory.getLogger(TicketbookService.class);

    /** viewing_record.memo VARCHAR(1000) */
    static final int MEMO_MAX = 1000;
    /** 고를 수 있는 가장 이른 연도 */
    static final int MIN_YEAR = 2000;

    private final TicketbookMapper mapper;
    private final ObjectMapper objectMapper;

    public TicketbookService(TicketbookMapper mapper, ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.objectMapper = objectMapper;
    }

    /** 한 해의 티켓북. year가 null이면 올해 */
    public TicketbookPage ticketbook(long memberId, Integer year) {
        LocalDateTime now = now();
        int y = checkYear(year, now);
        List<Entry> entries = entries(memberId, y, now);
        int viewed = (int) entries.stream().filter(e -> e.status() == EntryStatus.VIEWED).count();
        List<Integer> years = mapper.findYears(memberId);
        return new TicketbookPage(y, years, viewed, entries.size() - viewed, entries);
    }

    /**
     * 메모·별점 저장 (행사당 1건, 없으면 만든다). 공연이 시작됐거나 입장한 행사만.
     * 그 해 결산 캐시는 지워서 다음 조회 때 다시 계산한다.
     */
    @Transactional
    public Entry saveRecord(long memberId, long eventId, RecordRequest request) {
        Integer rating = request.rating();
        if (rating != null && (rating < 1 || rating > 5)) {
            throw new TicketbookException(HttpStatus.BAD_REQUEST, "별점은 1~5점으로 남겨 주세요.");
        }
        String memo = request.memo() == null ? null : request.memo().strip();
        if (memo != null && memo.isEmpty()) {
            memo = null;
        }
        if (memo != null && memo.length() > MEMO_MAX) {
            throw new TicketbookException(HttpStatus.BAD_REQUEST, "메모는 " + MEMO_MAX + "자까지 쓸 수 있어요.");
        }
        LocalDateTime now = now();
        TicketRef ref = mapper.findTicketRef(memberId, eventId);
        if (ref == null || ref.ticketId() == null) {
            throw new TicketbookException(HttpStatus.NOT_FOUND, "티켓북에 없는 행사예요.");
        }
        if (!isRecordEditable(ref.firstUsedAt(), ref.showStartsAt(), now)) {
            throw new TicketbookException(HttpStatus.CONFLICT, "관람한 뒤에 메모와 별점을 남길 수 있어요.");
        }
        LocalDateTime viewedAt = ref.firstUsedAt() != null ? ref.firstUsedAt() : ref.showStartsAt();

        RecordRow existing = mapper.findRecord(memberId, eventId);
        if (existing != null) {
            mapper.updateRecord(existing.recordId(), memberId, rating, memo);
        } else {
            try {
                mapper.insertRecord(memberId, eventId, ref.ticketId(), viewedAt, rating, memo);
            } catch (DuplicateKeyException e) {
                // 같은 행사에 동시에 두 번 저장한 경우: 먼저 들어간 기록을 고친다
                RecordRow raced = mapper.findRecord(memberId, eventId);
                if (raced == null) throw e;
                mapper.updateRecord(raced.recordId(), memberId, rating, memo);
            }
        }
        int year = ref.showStartsAt().getYear();
        mapper.deleteRecap(memberId, year);
        return entries(memberId, year, now).stream()
                .filter(e -> e.eventId() == eventId)
                .findFirst()
                .orElseThrow(() -> new TicketbookException(HttpStatus.NOT_FOUND, "티켓북에 없는 행사예요."));
    }

    /**
     * 연말 결산. 캐시가 {@link Policy#RECAP_CACHE_MINUTES}분 안에 만든 것이면 그대로 쓰고,
     * 아니면 다시 계산해 저장한다.
     */
    @Transactional
    public RecapStats recap(long memberId, Integer year) {
        LocalDateTime now = now();
        int y = checkYear(year, now);
        RecapCacheRow cached = mapper.findRecap(memberId, y);
        if (cached != null && cached.generatedAt().plusMinutes(Policy.RECAP_CACHE_MINUTES).isAfter(now)) {
            RecapStats stats = read(cached.stats());
            if (stats != null) {
                return stats;
            }
        }
        RecapStats stats = RecapCalculator.compute(y, entries(memberId, y, now), now);
        try {
            mapper.upsertRecap(memberId, y, objectMapper.writeValueAsString(stats), now);
        } catch (JsonProcessingException e) {
            log.warn("[H-04] 결산 캐시를 저장하지 못했습니다: member {}, {}년", memberId, y, e);
        }
        return stats;
    }

    private List<Entry> entries(long memberId, int year, LocalDateTime now) {
        LocalDateTime from = LocalDateTime.of(year, 1, 1, 0, 0);
        List<EntryRow> rows = mapper.findEntries(memberId, from, from.plusYears(1));
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, RecordRow> records = new HashMap<>();
        for (RecordRow r : mapper.findRecords(memberId, rows.stream().map(EntryRow::eventId).toList())) {
            records.putIfAbsent(r.eventId(), r);
        }
        return rows.stream().map(row -> toEntry(row, records.get(row.eventId()), now)).toList();
    }

    static Entry toEntry(EntryRow row, RecordRow record, LocalDateTime now) {
        boolean checkedIn = row.usedCount() > 0;
        boolean ended = row.showEndsAt() != null && !row.showEndsAt().isAfter(now);
        EntryStatus status = checkedIn || ended ? EntryStatus.VIEWED : EntryStatus.UPCOMING;
        LocalDateTime viewedAt = row.firstUsedAt() != null ? row.firstUsedAt() : row.showStartsAt();
        return new Entry(row.eventId(), row.title(), row.category(), row.genreName(), row.posterUrl(),
                row.venueName(), row.regionName(), row.showStartsAt(), row.ticketCount(), row.seatNames(),
                row.totalPrice(), status, checkedIn, viewedAt,
                record == null ? null : record.rating(), record == null ? null : record.memo(),
                isRecordEditable(row.firstUsedAt(), row.showStartsAt(), now), row.roundNo());
    }

    /** 입장했거나 공연이 시작됐으면 메모를 남길 수 있다 */
    static boolean isRecordEditable(LocalDateTime firstUsedAt, LocalDateTime showStartsAt, LocalDateTime now) {
        return firstUsedAt != null || (showStartsAt != null && !showStartsAt.isAfter(now));
    }

    private int checkYear(Integer year, LocalDateTime now) {
        int y = year == null ? now.getYear() : year;
        if (y < MIN_YEAR || y > now.getYear() + 1) {
            throw new TicketbookException(HttpStatus.BAD_REQUEST, "볼 수 없는 연도예요.");
        }
        return y;
    }

    private RecapStats read(String json) {
        try {
            return objectMapper.readValue(json, RecapStats.class);
        } catch (JsonProcessingException e) {
            log.warn("[H-04] 결산 캐시를 읽지 못해 다시 계산합니다", e);
            return null;
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
