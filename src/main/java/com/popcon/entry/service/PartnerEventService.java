package com.popcon.entry.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.entry.dto.EntryRows.PartnerEventRow;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import com.popcon.ticketing.service.TicketingRegistrationService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * [P] 관계자 센터 "내 행사": 내가 등록한(event.owner_member_id) 행사와 심사 상태. 소유자 범위는 SQL 조건으로 건다.
 * [P-03] 지정석 티켓팅은 지금 고칠 수 있는지(editable)를 수정 화면과 같은 판단으로 채워, 화면이 "수정"/"보기"를 가른다.
 * TODO(확인 필요): 일반예매(ENTRY) 행사 수정 화면은 아직 없다.
 */
@Service
public class PartnerEventService {

    /** [A-02] 정지된 관계자가 관계자 화면을 열 때 */
    public static final String SUSPENDED_MESSAGE = "정지된 계정은 행사를 등록하거나 관리할 수 없어요.";

    private final EntryRegistrationMapper mapper;
    private final TicketingRegistrationService ticketing;

    public PartnerEventService(EntryRegistrationMapper mapper, TicketingRegistrationService ticketing) {
        this.mapper = mapper;
        this.ticketing = ticketing;
    }

    @Transactional(readOnly = true)
    public PageResponse<PartnerEventRow> myEvents(long memberId, PageRequest page) {
        if (!mapper.isActivePartner(memberId)) {
            throw new EntryException(HttpStatus.FORBIDDEN,
                    mapper.isSuspended(memberId) ? SUSPENDED_MESSAGE : "관계자 계정만 볼 수 있어요.");
        }
        long count = mapper.countPartnerEvents(memberId);
        if (page.getOffset() >= count) {
            return new PageResponse<>(List.of(), count, page);
        }
        List<PartnerEventRow> rows = mapper.findPartnerEvents(memberId, page.getOffset(), page.getSize()).stream()
                .map(row -> "SEAT".equals(row.saleType()) && row.ticketingId() != null
                        ? row.withEditable(ticketing.isEditable(row.ticketingId()))
                        : row)
                .toList();
        return new PageResponse<>(rows, count, page);
    }
}
