package com.popcon.notification.controller;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.security.LoginMember;
import com.popcon.notification.domain.Notification;
import com.popcon.notification.dto.NotificationPageResponse;
import com.popcon.notification.dto.NotificationResponse;
import com.popcon.notification.dto.UnreadCountResponse;
import com.popcon.notification.service.NotificationService;
import com.popcon.notification.service.NotificationStreamService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;

/**
 * [N-01] 알림함 목록, [N-02] 읽음 처리, [N-05] 안 읽은 수(배지)와 실시간 연결(SSE).
 * 로그인 회원 본인 알림만 다룬다 (Mapper가 member_id로 범위를 묶음). /api/my/** 는 로그인 필요 (SecurityConfig).
 */
@RestController
@RequestMapping("/api/my/notifications")
public class NotificationController {

    private final NotificationService service;
    private final NotificationStreamService stream;

    public NotificationController(NotificationService service, NotificationStreamService stream) {
        this.service = service;
        this.stream = stream;
    }

    public record MarkReadResponse(boolean updated, long unreadCount) {}

    public record MarkAllReadResponse(int updated, long unreadCount) {}

    @GetMapping
    public ResponseEntity<NotificationPageResponse> list(@AuthenticationPrincipal LoginMember member,
                                                         @ModelAttribute PageRequest page) {
        long memberId = memberId(member);
        PageResponse<NotificationResponse> result = map(service.findPage(memberId, page), page);
        return noStore(new NotificationPageResponse(result, service.countUnread(memberId), now()));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<UnreadCountResponse> unreadCount(@AuthenticationPrincipal LoginMember member) {
        return noStore(new UnreadCountResponse(service.countUnread(memberId(member)), now()));
    }

    @PostMapping("/{notificationId}/read")
    public MarkReadResponse markRead(@AuthenticationPrincipal LoginMember member,
                                     @PathVariable("notificationId") long notificationId) {
        long memberId = memberId(member);
        boolean updated = service.markRead(memberId, notificationId);
        if (updated) stream.publishUnread(memberId);
        return new MarkReadResponse(updated, service.countUnread(memberId));
    }

    @PostMapping("/read-all")
    public MarkAllReadResponse markAllRead(@AuthenticationPrincipal LoginMember member) {
        long memberId = memberId(member);
        int updated = service.markAllRead(memberId);
        if (updated > 0) stream.publishUnread(memberId);
        return new MarkAllReadResponse(updated, service.countUnread(memberId));
    }

    /** 새 알림이 오면 event: unread, data: {count, serverTime} */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> stream(@AuthenticationPrincipal LoginMember member) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                // 프록시(nginx)가 SSE를 모아 두지 않게
                .header("X-Accel-Buffering", "no")
                .body(stream.connect(memberId(member)));
    }

    private static PageResponse<NotificationResponse> map(PageResponse<Notification> rows,
                                                          PageRequest page) {
        return new PageResponse<>(rows.getContent().stream().map(NotificationResponse::from).toList(),
                rows.getTotalCount(), page);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE).withNano(0);
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /** 정지 회원도 알림은 볼 수 있다 (읽음 처리 POST는 SuspendedMemberInterceptor가 막는다) */
    private static long memberId(LoginMember member) {
        if (member == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return member.getMemberId();
    }
}
