package com.popcon.review.service;

import com.popcon.event.domain.Event;
import com.popcon.event.mapper.EventMapper;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.review.domain.Report;
import com.popcon.review.domain.Review;
import com.popcon.review.mapper.ReportMapper;
import com.popcon.review.mapper.ReviewMapper;
import com.popcon.search.service.EventIndexChangedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [C] 신고 접수와 관리자 처리 */
class ReportServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul"));
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 29, 12, 0);
    private static final long ADMIN = 1L;

    private ReportMapper reportMapper;
    private ReviewMapper reviewMapper;
    private EventMapper eventMapper;
    private AdminGuard adminGuard;
    private NotificationService notifications;
    private ApplicationEventPublisher events;
    private ReportService service;

    @BeforeEach
    void setUp() {
        reportMapper = mock(ReportMapper.class);
        reviewMapper = mock(ReviewMapper.class);
        eventMapper = mock(EventMapper.class);
        adminGuard = mock(AdminGuard.class);
        notifications = mock(NotificationService.class);
        events = mock(ApplicationEventPublisher.class);
        service = new ReportService(reportMapper, reviewMapper, eventMapper, adminGuard, notifications, events, CLOCK);
    }

    @Test
    void 리뷰를_신고하면_신고_수를_올린다() {
        when(reviewMapper.findById(3L)).thenReturn(new Review(3L, 10L, 7L, null, 1, "광고", "VISIBLE"));

        service.report(5L, "review", 3L, "spam", null);

        verify(reportMapper).insert(5L, "REVIEW", 3L, "SPAM", null);
        verify(reviewMapper).increaseReportCount(3L);
    }

    @Test
    void 내_리뷰_중복_신고_기타_사유_빈칸은_막는다() {
        when(reviewMapper.findById(3L)).thenReturn(new Review(3L, 10L, 5L, null, 1, "내 글", "VISIBLE"));
        assertThatThrownBy(() -> service.report(5L, "REVIEW", 3L, "SPAM", null))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));

        when(reviewMapper.findById(4L)).thenReturn(new Review(4L, 10L, 7L, null, 1, "남의 글", "VISIBLE"));
        doThrow(new DuplicateKeyException("uk_report_once"))
                .when(reportMapper).insert(5L, "REVIEW", 4L, "ABUSE", null);
        assertThatThrownBy(() -> service.report(5L, "REVIEW", 4L, "ABUSE", null))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(reviewMapper, never()).increaseReportCount(4L);

        assertThatThrownBy(() -> service.report(5L, "REVIEW", 4L, "ETC", "  "))
                .isInstanceOf(ReviewException.class);
        assertThatThrownBy(() -> service.report(5L, "FUNDING", 4L, "SPAM", null))
                .isInstanceOf(ReviewException.class);
    }

    @Test
    void 리뷰_신고를_숨김_처리하면_리뷰를_숨기고_작성자에게_알리고_같은_대상_신고를_닫는다() {
        when(reportMapper.findById(20L)).thenReturn(new Report(20L, 5L, "REVIEW", 3L, "PENDING"));
        when(reviewMapper.findById(3L)).thenReturn(new Review(3L, 10L, 7L, null, 1, "광고", "VISIBLE"));
        when(reviewMapper.hide(3L)).thenReturn(1);
        when(reportMapper.markTargetHandled("REVIEW", 3L, "ACCEPTED", ADMIN, NOW)).thenReturn(2);

        assertThat(service.hideTarget(ADMIN, 20L)).isEqualTo(2);

        verify(adminGuard).requireActiveAdmin(ADMIN);
        verify(notifications).notifyAfterCommit(eq(7L), eq(NotificationType.SYSTEM), anyString(), anyString(),
                eq("/popspot/index.html?event=10"));
    }

    @Test
    void 행사_신고를_숨김_처리하면_행사를_숨기고_색인을_다시_한다() {
        when(reportMapper.findById(21L)).thenReturn(new Report(21L, 5L, "EVENT", 10L, "PENDING"));
        when(reportMapper.hideEvent(eq(10L), anyString())).thenReturn(1);
        when(reportMapper.findEventOwner(10L)).thenReturn(8L);

        service.hideTarget(ADMIN, 21L);

        verify(events).publishEvent(new EventIndexChangedEvent(10L));
        verify(notifications).notifyAfterCommit(eq(8L), eq(NotificationType.SYSTEM), anyString(), anyString(),
                anyString());
        verify(reportMapper).markTargetHandled("EVENT", 10L, "ACCEPTED", ADMIN, NOW);
    }

    @Test
    void 이미_처리된_신고는_409_관리자가_아니면_처리하지_않는다() {
        when(reportMapper.findById(22L)).thenReturn(new Report(22L, 5L, "REVIEW", 3L, "REJECTED"));
        assertThatThrownBy(() -> service.dismiss(ADMIN, 22L))
                .isInstanceOfSatisfying(ReviewException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));

        doThrow(new AdminActionException(HttpStatus.FORBIDDEN, "관리자 권한이 없습니다."))
                .when(adminGuard).requireActiveAdmin(2L);
        assertThatThrownBy(() -> service.hideTarget(2L, 22L)).isInstanceOf(AdminActionException.class);
        verify(reviewMapper, never()).hide(anyLong());
        verify(reportMapper, never()).markHandled(anyLong(), anyString(), anyLong(), any());
    }

    @Test
    void 내가_등록한_행사는_신고할_수_없다() {
        Event event = new Event();
        event.setEventId(10L);
        event.setOwnerMemberId(5L);
        when(eventMapper.findById(10L)).thenReturn(event);
        assertThatThrownBy(() -> service.report(5L, "EVENT", 10L, "FALSE_INFO", null))
                .isInstanceOf(ReviewException.class);
    }
}
