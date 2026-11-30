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

    @Transactional
    public void approve(Long adminId, long eventId) {
        adminGuard.requireActiveAdmin(adminId);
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

    private void requirePending(int updated) {
        if (updated != 1) {
            throw new AdminActionException(HttpStatus.CONFLICT, "이미 처리됐거나 심사 대기 중인 티켓팅이 아니에요.");
        }
    }
}
