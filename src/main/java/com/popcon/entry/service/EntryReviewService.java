package com.popcon.entry.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.entry.dto.EntryRows.EntryReviewRow;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.search.service.EventIndexChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [P] 관리자 일반예매(입장권) 행사 심사. 지정석 티켓팅 심사(TicketingReviewService)와 같은 규칙.
 * 승인·반려 뒤 검색 색인을 다시 하고(커밋 후), 등록한 관계자에게 알린다.
 */
@Service
public class EntryReviewService {

    public enum Status { PENDING, APPROVED, REJECTED }

    private final AdminGuard adminGuard;
    private final EntryRegistrationMapper mapper;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher events;

    public EntryReviewService(AdminGuard adminGuard, EntryRegistrationMapper mapper,
                              NotificationService notificationService, ApplicationEventPublisher events) {
        this.adminGuard = adminGuard;
        this.mapper = mapper;
        this.notificationService = notificationService;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public PageResponse<EntryReviewRow> list(Long adminId, Status status, PageRequest page) {
        adminGuard.requireActiveAdmin(adminId);
        long count = mapper.countEntryReview(status.name());
        if (page.getOffset() >= count) {
            return new PageResponse<>(List.of(), count, page);
        }
        return new PageResponse<>(mapper.findEntryReviewPage(status.name(), page.getOffset(), page.getSize()),
                count, page);
    }

    @Transactional
    public void approve(Long adminId, long eventId) {
        adminGuard.requireActiveAdmin(adminId);
        requirePending(mapper.approveEntry(eventId, LocalDateTime.now(Policy.ZONE).withNano(0)));
        events.publishEvent(new EventIndexChangedEvent(eventId));
        notifyOwner(eventId, "등록한 행사가 승인됐어요", "이제 행사 페이지에서 예매를 받을 수 있어요.",
                "/popspot/index.html?event=" + eventId);
    }

    @Transactional
    public void reject(Long adminId, long eventId, String reason) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        requirePending(mapper.rejectEntry(eventId, trimmed));
        events.publishEvent(new EventIndexChangedEvent(eventId));
        notifyOwner(eventId, "등록한 행사가 반려됐어요", "사유: " + trimmed, "/popspot/index.html?tab=partner");
    }

    private void notifyOwner(long eventId, String title, String body, String link) {
        Long owner = mapper.findOwner(eventId);
        if (owner != null) {
            notificationService.notifyAfterCommit(owner, NotificationType.SYSTEM, title, body, link);
        }
    }

    private static void requirePending(int updated) {
        if (updated != 1) {
            throw new AdminActionException(HttpStatus.CONFLICT, "이미 처리됐거나 심사 대기 중인 일반예매 행사가 아니에요.");
        }
    }
}
