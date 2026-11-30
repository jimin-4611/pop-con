package com.popcon.review.service;

import org.springframework.beans.factory.annotation.Autowired;
import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.review.domain.Report;
import com.popcon.review.domain.Review;
import com.popcon.review.dto.AdminReportRow;
import com.popcon.review.mapper.ReportMapper;
import com.popcon.review.mapper.ReviewMapper;
import com.popcon.search.service.EventIndexChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * [C] 신고 (행사·리뷰)와 관리자 처리.
 * 관리자가 "숨김"으로 처리하면 대상(리뷰 → HIDDEN, 행사 → HIDDEN)을 숨기고 같은 대상의 처리 대기 신고를 모두 ACCEPTED로 닫는다.
 * "문제 없음"은 그 신고 한 건만 REJECTED.
 * TODO(확인 필요): 신고 누적 자동 숨김, 신고자 알림 여부는 설계서 기준 확인.
 */
@Service
public class ReportService {

    private final ReportMapper reportMapper;
    private final ReviewMapper reviewMapper;
    private final EventMapper eventMapper;
    private final AdminGuard adminGuard;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Autowired
    public ReportService(ReportMapper reportMapper, ReviewMapper reviewMapper, EventMapper eventMapper,
                         AdminGuard adminGuard, NotificationService notificationService,
                         ApplicationEventPublisher events) {
        this(reportMapper, reviewMapper, eventMapper, adminGuard, notificationService, events,
                Clock.system(Policy.ZONE));
    }

    ReportService(ReportMapper reportMapper, ReviewMapper reviewMapper, EventMapper eventMapper,
                  AdminGuard adminGuard, NotificationService notificationService, ApplicationEventPublisher events,
                  Clock clock) {
        this.reportMapper = reportMapper;
        this.reviewMapper = reviewMapper;
        this.eventMapper = eventMapper;
        this.adminGuard = adminGuard;
        this.notificationService = notificationService;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public void report(long memberId, String targetType, Long targetId, String reasonCode, String detail) {
        Report.TargetType type = parse(Report.TargetType.class, targetType, "신고 대상을 확인해 주세요.");
        Report.Reason reason = parse(Report.Reason.class, reasonCode, "신고 사유를 골라 주세요.");
        if (targetId == null) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "신고 대상을 확인해 주세요.");
        }
        String text = detail == null || detail.isBlank() ? null : detail.strip();
        if (text != null && text.length() > Policy.REPORT_DETAIL_MAX_LENGTH) {
            throw new ReviewException(HttpStatus.BAD_REQUEST,
                    "추가 설명은 " + Policy.REPORT_DETAIL_MAX_LENGTH + "자까지 쓸 수 있어요.");
        }
        if (reason == Report.Reason.ETC && text == null) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "기타 사유는 내용을 적어 주세요.");
        }

        if (type == Report.TargetType.REVIEW) {
            Review review = reviewMapper.findById(targetId);
            if (review == null || !review.isVisible()) {
                throw new ReviewException(HttpStatus.NOT_FOUND, "리뷰를 찾을 수 없어요.");
            }
            if (review.memberId() == memberId) {
                throw new ReviewException(HttpStatus.BAD_REQUEST, "내가 쓴 리뷰는 신고할 수 없어요.");
            }
        } else {
            Event event = eventMapper.findById(targetId);
            if (event == null) {
                throw new ReviewException(HttpStatus.NOT_FOUND, "행사를 찾을 수 없어요.");
            }
            if (Objects.equals(event.getOwnerMemberId(), memberId)) {
                throw new ReviewException(HttpStatus.BAD_REQUEST, "내가 등록한 행사는 신고할 수 없어요.");
            }
        }

        try {
            reportMapper.insert(memberId, type.name(), targetId, reason.name(), text);
        } catch (DuplicateKeyException e) {
            throw new ReviewException(HttpStatus.CONFLICT, "이미 신고했어요. 관리자가 확인하고 있어요.");
        }
        if (type == Report.TargetType.REVIEW) {
            reviewMapper.increaseReportCount(targetId);
        }
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminReportRow> adminList(Long adminId, String status, PageRequest page) {
        adminGuard.requireActiveAdmin(adminId);
        String s = status == null ? Report.PENDING : status.trim().toUpperCase(Locale.ROOT);
        if (!List.of(Report.PENDING, Report.ACCEPTED, Report.REJECTED).contains(s)) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "처리 상태를 확인해 주세요.");
        }
        long count = reportMapper.countByStatus(s);
        if (page.getOffset() >= count) {
            return new PageResponse<>(List.of(), count, page);
        }
        return new PageResponse<>(reportMapper.findAdminPage(s, page.getOffset(), page.getSize()), count, page);
    }

    /** 신고 대상을 숨기고 같은 대상의 처리 대기 신고를 모두 닫는다. @return 닫은 신고 수 */
    @Transactional
    public int hideTarget(Long adminId, long reportId) {
        adminGuard.requireActiveAdmin(adminId);
        Report report = requirePending(reportId);
        LocalDateTime now = LocalDateTime.now(clock).withNano(0);

        if (Report.TargetType.REVIEW.name().equals(report.targetType())) {
            Review review = reviewMapper.findById(report.targetId());
            if (review != null && reviewMapper.hide(review.reviewId()) == 1) {
                notificationService.notifyAfterCommit(review.memberId(), NotificationType.SYSTEM,
                        "리뷰가 숨김 처리됐어요", "신고 검토 결과 운영 정책에 맞지 않아 리뷰를 숨겼어요.",
                        "/popspot/index.html?event=" + review.eventId());
            }
        } else if (Report.TargetType.EVENT.name().equals(report.targetType())) {
            long eventId = report.targetId();
            String reason = "신고 처리로 숨김 (신고 #" + reportId + ")";
            if (reportMapper.hideEvent(eventId, reason) == 1) {
                reportMapper.hideRounds(eventId, reason);
                events.publishEvent(new EventIndexChangedEvent(eventId));
                Long owner = reportMapper.findEventOwner(eventId);
                if (owner != null) {
                    notificationService.notifyAfterCommit(owner, NotificationType.SYSTEM,
                            "등록한 행사가 숨김 처리됐어요", "신고 검토 결과 행사를 숨겼어요. 자세한 내용은 운영팀에 문의해 주세요.",
                            "/popspot/index.html?tab=partner");
                }
            }
        } else {
            throw new ReviewException(HttpStatus.BAD_REQUEST, "이 화면에서 처리할 수 없는 신고예요.");
        }
        return reportMapper.markTargetHandled(report.targetType(), report.targetId(), Report.ACCEPTED, adminId, now);
    }

    /** 문제 없음: 이 신고 한 건만 닫는다 */
    @Transactional
    public void dismiss(Long adminId, long reportId) {
        adminGuard.requireActiveAdmin(adminId);
        requirePending(reportId);
        if (reportMapper.markHandled(reportId, Report.REJECTED, adminId, LocalDateTime.now(clock).withNano(0)) != 1) {
            throw new ReviewException(HttpStatus.CONFLICT, "이미 처리된 신고예요.");
        }
    }

    private Report requirePending(long reportId) {
        Report report = reportMapper.findById(reportId);
        if (report == null) {
            throw new ReviewException(HttpStatus.NOT_FOUND, "신고를 찾을 수 없어요.");
        }
        if (!Report.PENDING.equals(report.status())) {
            throw new ReviewException(HttpStatus.CONFLICT, "이미 처리된 신고예요.");
        }
        return report;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, message);
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ReviewException(HttpStatus.BAD_REQUEST, message);
        }
    }
}
