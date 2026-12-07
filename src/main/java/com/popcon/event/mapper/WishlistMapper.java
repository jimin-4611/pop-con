package com.popcon.event.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.event.dto.EventCard;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface WishlistMapper {
    List<EventCard> findAll(@Param("memberId") long memberId, @Param("page") PageRequest page);

    long countAll(@Param("memberId") long memberId);

    EventCard findById(@Param("eventId") long eventId);

    /** @return 새로 찜했으면 1, 이미 찜했으면 0 */
    int insert(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** @return 지웠으면 1, 찜이 없었으면 0 */
    int deleteById(@Param("memberId") long memberId, @Param("eventId") long eventId);

    /** event.wish_count + 1 (DB에서 더한다) */
    int increaseWishCount(@Param("eventId") long eventId);

    /** event.wish_count - 1. 0 밑으로는 내리지 않는다 */
    int decreaseWishCount(@Param("eventId") long eventId);
}
