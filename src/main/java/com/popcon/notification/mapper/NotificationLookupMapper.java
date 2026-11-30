package com.popcon.notification.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * [N-03] 알림 문구를 만들 때 필요한 행사 이름·주최 회원 조회.
 * 다른 파트의 Mapper를 고치지 않으려고 알림 쪽에 따로 둔다. 읽기만 한다.
 */
@Mapper
public interface NotificationLookupMapper {

    /** roundNo: [P][T] 회차로 나눠 파는 행사의 회차 번호 (회차가 없으면 null) */
    record EventBrief(long eventId, String title, Long ownerMemberId, Integer roundNo) {}

    /** 상태와 관계없이 행사 한 건. 없으면 null */
    EventBrief findEventBrief(@Param("eventId") long eventId);

    /** 티켓이 속한 행사. 없으면 null */
    EventBrief findEventBriefByTicket(@Param("ticketId") long ticketId);
}
