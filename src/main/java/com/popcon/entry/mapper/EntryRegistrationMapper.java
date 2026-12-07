package com.popcon.entry.mapper;

import com.popcon.entry.dto.EntryInserts.NewEntryEvent;
import com.popcon.entry.dto.EntryInserts.NewSchedule;
import com.popcon.entry.dto.EntryInserts.NewVenue;
import com.popcon.entry.dto.EntryRows.EntryReviewRow;
import com.popcon.entry.dto.EntryRows.PartnerEventRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [P] 관계자 일반예매 등록, "내 행사" 목록, 관리자 일반예매 심사 */
@Mapper
public interface EntryRegistrationMapper {

    /** 승인된 '행사 주최(ORGANIZER)' 관계자이고 정상 계정인지 (세션 권한은 로그인 시점 값이라 DB로 다시 본다) */
    boolean isActiveOrganizer(@Param("memberId") long memberId);

    /** 정상 관계자 계정인지 (유형 무관) */
    boolean isActivePartner(@Param("memberId") long memberId);

    /** [A-02] 정지된 회원인지 (막힌 이유를 알려 주려고) */
    boolean isSuspended(@Param("memberId") long memberId);

    int insertVenue(NewVenue venue);

    int insertEvent(NewEntryEvent event);

    int insertSchedule(NewSchedule schedule);

    int insertTicketType(@Param("eventId") long eventId, @Param("scheduleId") long scheduleId,
                         @Param("name") String name, @Param("price") int price, @Param("totalQty") int totalQty,
                         @Param("maxPerMember") int maxPerMember, @Param("sortOrder") int sortOrder);

    List<PartnerEventRow> findPartnerEvents(@Param("ownerId") long ownerId, @Param("offset") int offset,
                                            @Param("size") int size);

    long countPartnerEvents(@Param("ownerId") long ownerId);

    List<EntryReviewRow> findEntryReviewPage(@Param("status") String status, @Param("offset") int offset,
                                             @Param("size") int size);

    long countEntryReview(@Param("status") String status);

    int approveEntry(@Param("eventId") long eventId, @Param("approvedAt") LocalDateTime approvedAt);

    int rejectEntry(@Param("eventId") long eventId, @Param("reason") String reason);

    Long findOwner(@Param("eventId") long eventId);
}
