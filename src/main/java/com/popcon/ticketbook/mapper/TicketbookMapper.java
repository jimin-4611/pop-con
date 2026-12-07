package com.popcon.ticketbook.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [H-01] 티켓북, [H-02] 관람 기록(메모·별점), [H-04] 연말 결산.
 * 티켓북은 회원이 지금 가진 티켓(ticket: ISSUED / TRANSFERRING / USED)을 행사별로 묶어 만든다.
 * 취소·양도로 무효가 된 티켓(VOID)은 빠진다. 레코드 생성자 순서대로 컬럼을 고른다.
 */
@Mapper
public interface TicketbookMapper {

    /**
     * 행사 1건 = 티켓북 한 칸. 공연 시각이 없으면 행사 시작일 0시 / 종료일 다음날 0시로 본다 (03 파일 규칙).
     * 회차로 나눠 파는 행사는 회차(행사 행)마다 한 칸이고 roundNo가 그 회차 번호다 (단일 공연은 null).
     */
    record EntryRow(long eventId, String title, String category, String genreName, String posterUrl,
                    String venueName, String regionName, LocalDateTime showStartsAt, LocalDateTime showEndsAt,
                    int ticketCount, int usedCount, long totalPrice, long firstTicketId, LocalDateTime firstUsedAt,
                    String seatNames, Integer roundNo) {}

    /** viewing_record (source = TICKET) */
    record RecordRow(long recordId, long eventId, Integer rating, String memo, LocalDateTime viewedAt) {}

    /** 메모를 붙일 대표 티켓 (그 행사에서 가진 티켓 중 ID가 가장 작은 것) */
    record TicketRef(Long ticketId, LocalDateTime firstUsedAt, LocalDateTime showStartsAt,
                     LocalDateTime showEndsAt) {}

    /** yearly_recap 캐시 */
    record RecapCacheRow(long recapId, String stats, LocalDateTime generatedAt) {}

    /** [from, to) 사이에 시작한 행사의 티켓을 행사별로 묶는다. 최근 행사부터 */
    List<EntryRow> findEntries(@Param("memberId") long memberId, @Param("from") LocalDateTime from,
                               @Param("to") LocalDateTime to);

    /** 티켓이 있는 연도 (최근 연도부터) */
    List<Integer> findYears(@Param("memberId") long memberId);

    /** 여러 행사의 관람 기록을 한 번에 (행사마다 따로 조회하지 않는다) */
    List<RecordRow> findRecords(@Param("memberId") long memberId, @Param("eventIds") List<Long> eventIds);

    RecordRow findRecord(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** 이 회원이 이 행사에서 가진 티켓. 없으면 null */
    TicketRef findTicketRef(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /**
     * 관람 기록 추가. 같은 대표 티켓(ticket_id UNIQUE)의 기록이 이미 있으면 그 행의 별점·메모를 고친다
     * (동시에 두 번 저장한 경우). 본인 기록이 아니면 고치지 않는다
     */
    int upsertRecord(@Param("memberId") long memberId, @Param("eventId") long eventId,
                     @Param("ticketId") long ticketId, @Param("viewedAt") LocalDateTime viewedAt,
                     @Param("rating") Integer rating, @Param("memo") String memo);

    /** 본인 기록만 고친다. 0행이면 남의 기록이거나 없는 기록 */
    int updateRecord(@Param("recordId") long recordId, @Param("memberId") long memberId,
                     @Param("rating") Integer rating, @Param("memo") String memo);

    RecapCacheRow findRecap(@Param("memberId") long memberId, @Param("year") int year);

    /** 회원·연도당 1건 (uk_yearly_recap_member_year). 있으면 덮어쓴다 */
    int upsertRecap(@Param("memberId") long memberId, @Param("year") int year, @Param("stats") String stats,
                    @Param("now") LocalDateTime now);

    /** 관람 기록이 바뀌면 그 해 결산 캐시를 지운다 */
    int deleteRecap(@Param("memberId") long memberId, @Param("year") int year);
}
