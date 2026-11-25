package com.popcon.event.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.mapper.WishlistMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** [C-07] 회원별 행사 찜을 관리한다. */
@Service
public class WishlistService {
    private final WishlistMapper mapper;

    public WishlistService(WishlistMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<EventSummaryResponse> list(long memberId, PageRequest page) {
        var events = mapper.findAll(memberId, page).stream()
                .map(EventSummaryResponse::from)
                .toList();
        return new PageResponse<>(events, mapper.countAll(memberId), page);
    }

    @Transactional
    public EventSummaryResponse add(long memberId, long eventId) {
        var event = mapper.findById(eventId);
        if (event == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "공개된 행사를 찾을 수 없어요.");
        }
        mapper.insert(memberId, eventId);
        return EventSummaryResponse.from(event);
    }

    @Transactional
    public void remove(long memberId, long eventId) {
        mapper.deleteById(memberId, eventId);
    }
}
