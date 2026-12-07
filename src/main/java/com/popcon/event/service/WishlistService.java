package com.popcon.event.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSummaryResponse;
import com.popcon.event.mapper.WishlistMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** [C-07] 회원별 행사 찜을 관리한다. event.wish_count는 찜 행이 실제로 생기거나 지워졌을 때만 ±1 한다 */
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
        int inserted;
        try {
            inserted = mapper.insert(memberId, eventId);
        } catch (DuplicateKeyException e) {
            inserted = 0;
        }
        if (inserted == 1) {
            mapper.increaseWishCount(eventId);
            // 위에서 읽은 카드는 올리기 전 값이라 응답에도 내 찜을 더한다 (상세 조회와 같은 값)
            event.setWishCount(event.getWishCount() + 1);
        }
        return EventSummaryResponse.from(event);
    }

    @Transactional
    public void remove(long memberId, long eventId) {
        if (mapper.deleteById(memberId, eventId) == 1) mapper.decreaseWishCount(eventId);
    }
}
