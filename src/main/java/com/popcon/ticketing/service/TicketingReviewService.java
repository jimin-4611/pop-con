package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.service.ActivityNotifier;
import com.popcon.ticketing.dto.TicketingReviewRow;
import com.popcon.ticketing.mapper.TicketingReviewMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class TicketingReviewService {
    public enum Status { PENDING, APPROVED, REJECTED }

    private final AdminGuard adminGuard;
    private final TicketingReviewMapper mapper;
    private final ActivityNotifier notifier;

    public TicketingReviewService(AdminGuard adminGuard, TicketingReviewMapper mapper, ActivityNotifier notifier) {
        this.adminGuard = adminGuard;
        this.mapper = mapper;
        this.notifier = notifier;
    }

    @Transactional(readOnly = true)
    public PageResponse<TicketingReviewRow> list(Long adminId, Status status, PageRequest page) {
        adminGuard.requireActiveAdmin(adminId);
        long count = mapper.count(status.name());
        if ((long) (page.getPage() - 1) * page.getSize() >= count) {
            return new PageResponse<>(java.util.List.of(), count, page);
        }
        return new PageResponse<>(mapper.findPage(status.name(), page.getOffset(), page.getSize()), count, page);
    }

    /**
     * [P] 승인은 관리자가 본 내용(배치도 version, 목록의 version)에만 한다 (AGENTS.md 4장 ③).
     * 관계자 수정(TicketingRegistrationService.update)은 배치도 version을 먼저 올리고 행사를 고치므로,
     * 같은 순서(배치도 → 행사)로 잠가 교착 없이 심사 중 수정과 승인 중 하나만 먼저 끝나게 한다.
     */
    @Transactional
    public void approve(Long adminId, long eventId, int version) {
        adminGuard.requireActiveAdmin(adminId);
        Integer current = mapper.lockPendingLayoutVersion(eventId);
        if (current == null) requirePending(0);
        if (current != version) {
            throw new AdminActionException(HttpStatus.CONFLICT, CONTENT_CHANGED);
        }
        LocalDateTime approvedAt = LocalDateTime.now(Policy.ZONE).withNano(0);
        requirePending(mapper.approve(eventId, approvedAt));
        mapper.approveRounds(eventId, approvedAt);
        notifier.ticketingApproved(eventId); // [N-03] 커밋 후 관계자에게 알림
    }

    @Transactional
    public void reject(Long adminId, long eventId, String reason) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        requirePending(mapper.reject(eventId, trimmed));
        mapper.rejectRounds(eventId, trimmed);
        notifier.ticketingRejected(eventId, trimmed); // [N-03] 커밋 후 관계자에게 알림
    }

    static final String CONTENT_CHANGED = "관계자가 심사 중에 내용을 고쳤어요. 목록을 다시 불러왔으니 바뀐 내용을 확인한 뒤 승인해 주세요.";

    private void requirePending(int updated) {
        if (updated != 1) {
            throw new AdminActionException(HttpStatus.CONFLICT, "이미 처리됐거나 심사 대기 중인 티켓팅이 아니에요.");
        }
    }
}
