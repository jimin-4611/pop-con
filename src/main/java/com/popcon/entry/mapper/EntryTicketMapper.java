package com.popcon.entry.mapper;

import com.popcon.entry.dto.EntryInserts.NewEntryHold;
import com.popcon.entry.dto.EntryRows.ExpiredHold;
import com.popcon.entry.dto.EntryRows.Hold;
import com.popcon.entry.dto.EntryRows.SaleTarget;
import com.popcon.entry.dto.EntryRows.TicketTypeRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [P] 입장권 권종·선점·구매 (entry_ticket_type, entry_hold).
 * 수량(held_qty, sold_qty)은 AGENTS.md 4장 ② 조건부 UPDATE로만 바꾼다. 반환 행 수가 0이면 재고 부족 또는 이미 처리됨.
 */
@Mapper
public interface EntryTicketMapper {

    List<TicketTypeRow> findTypesByEvent(@Param("eventId") long eventId);

    SaleTarget findSaleTarget(@Param("ticketTypeId") long ticketTypeId);

    /** 회원 행 잠금: 같은 회원의 동시 선점을 줄 세워 매수 제한을 지킨다. 이메일 인증 여부를 돌려준다 */
    Boolean lockMemberEmailVerified(@Param("memberId") long memberId);

    /** 이 회원이 같은 회차(회차가 없으면 같은 행사)에 가진 입장권 수: 선점 중(만료 전) + 구매 완료 */
    int sumOwnedQty(@Param("memberId") long memberId, @Param("eventId") long eventId,
                    @Param("scheduleId") Long scheduleId, @Param("now") LocalDateTime now);

    /** ② 선점: held_qty += qty (판매 중이고 남은 수량이 충분할 때만) */
    int increaseHeld(@Param("ticketTypeId") long ticketTypeId, @Param("qty") int qty);

    /** 결제 완료: held → sold */
    int moveHeldToSold(@Param("ticketTypeId") long ticketTypeId, @Param("qty") int qty);

    /** 선점 반환 (포기·만료): held_qty -= qty */
    int decreaseHeld(@Param("ticketTypeId") long ticketTypeId, @Param("qty") int qty);

    int insertHold(NewEntryHold hold);

    Hold findHold(@Param("holdId") long holdId);

    /** HOLD → CONFIRMED. 본인·만료 전일 때만 */
    int confirmHold(@Param("holdId") long holdId, @Param("memberId") long memberId, @Param("now") LocalDateTime now);

    /** HOLD → RELEASED (본인 포기) */
    int releaseHold(@Param("holdId") long holdId, @Param("memberId") long memberId, @Param("now") LocalDateTime now);

    /** HOLD → EXPIRED (만료 시각이 지난 것만) */
    int expireHold(@Param("holdId") long holdId, @Param("now") LocalDateTime now);

    List<ExpiredHold> findExpiredHolds(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 내 입장권 구매 (선점 중·구매 완료), 최근 순 */
    List<Hold> findMyHolds(@Param("memberId") long memberId, @Param("limit") int limit);
}
