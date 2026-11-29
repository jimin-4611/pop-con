package com.popcon.entry.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.entry.dto.EntryRows.PartnerEventRow;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * [P] 관계자 센터 "내 행사": 내가 등록한(event.owner_member_id) 행사와 심사 상태. 소유자 범위는 SQL 조건으로 건다.
 * TODO(확인 필요): 등록한 행사 수정 화면이 아직 없어 화면은 상세 보기·새로 등록만 연결한다.
 */
@Service
public class PartnerEventService {

    private final EntryRegistrationMapper mapper;

    public PartnerEventService(EntryRegistrationMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<PartnerEventRow> myEvents(long memberId, PageRequest page) {
        if (!mapper.isActivePartner(memberId)) {
            throw new EntryException(HttpStatus.FORBIDDEN, "관계자 계정만 볼 수 있어요.");
        }
        long count = mapper.countPartnerEvents(memberId);
        if (page.getOffset() >= count) {
            return new PageResponse<>(List.of(), count, page);
        }
        return new PageResponse<>(mapper.findPartnerEvents(memberId, page.getOffset(), page.getSize()), count, page);
    }
}
