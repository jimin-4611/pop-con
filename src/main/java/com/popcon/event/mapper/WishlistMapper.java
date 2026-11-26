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

    void insert(@Param("memberId") long memberId, @Param("eventId") long eventId);

    void deleteById(@Param("memberId") long memberId, @Param("eventId") long eventId);
}
