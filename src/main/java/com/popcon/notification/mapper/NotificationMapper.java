package com.popcon.notification.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.notification.domain.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [N] 알림함. 모든 조회·수정은 member_id로 범위를 묶는다 (남의 알림을 읽거나 바꾸지 못하게) */
@Mapper
public interface NotificationMapper {

    int insert(Notification notification);

    /** 여러 행 INSERT. 만든 ID는 각 알림의 notificationId에 채운다 */
    int insertAll(@Param("list") List<Notification> notifications);

    /** 최신순 한 페이지 */
    List<Notification> findByMember(@Param("memberId") long memberId, @Param("page") PageRequest page);

    long countByMember(@Param("memberId") long memberId);

    long countUnread(@Param("memberId") long memberId);

    /** @return 바뀐 행 수. 남의 알림이거나 이미 읽었으면 0 */
    int markRead(@Param("notificationId") long notificationId, @Param("memberId") long memberId,
                 @Param("now") LocalDateTime now);

    /** @return 읽음으로 바뀐 행 수 */
    int markAllRead(@Param("memberId") long memberId, @Param("now") LocalDateTime now);
}
