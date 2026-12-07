package com.popcon.notification.service;

import com.popcon.common.constant.Policy;
import com.popcon.member.domain.Member;
import com.popcon.member.security.LoginMember;
import com.popcon.member.security.MemberSessionsRevokedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.event.LogoutSuccessEvent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [N-05] 알림 배지 실시간 연결 */
class NotificationStreamServiceTest {

    private NotificationService notifications;
    private NotificationStreamService stream;

    @BeforeEach
    void setUp() {
        notifications = mock(NotificationService.class);
        stream = new NotificationStreamService(notifications);
        when(notifications.countUnread(1L)).thenReturn(3L);
    }

    @Test
    void 연결하면_안_읽은_수를_바로_한_번_보낸다() {
        SseEmitter emitter = stream.connect(1L);

        assertThat(emitter).isNotNull();
        assertThat(stream.connectionCount(1L)).isEqualTo(1);
        verify(notifications).countUnread(1L);
    }

    @Test
    void 새_알림은_그_회원_연결에만_보낸다() {
        stream.connect(1L);

        stream.onCreated(new NotificationCreatedEvent(100L, 2L, "SYSTEM")); // 다른 회원: 연결 없음
        stream.onCreated(new NotificationCreatedEvent(101L, 1L, "SYSTEM"));

        verify(notifications, times(2)).countUnread(1L); // 연결할 때 1번 + 알림 1번
    }

    @Test
    void 서버가_여러_대면_새_알림을_중계로_보내고_받은_뒤에만_내_연결로_보낸다() {
        NotificationRelay relay = mock(NotificationRelay.class);
        when(relay.broadcast(1L)).thenReturn(true);
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        beans.addBean("relay", relay);
        NotificationStreamService clustered = new NotificationStreamService(notifications, beans.getBeanProvider(NotificationRelay.class));
        clustered.connect(1L);

        clustered.onCreated(new NotificationCreatedEvent(101L, 1L, "SYSTEM"));
        verify(relay).broadcast(1L);
        verify(notifications, times(1)).countUnread(1L); // 연결할 때만. 직접 보내지 않는다 (중계로 받으면 보냄)

        clustered.onRelayed(new NotificationRelay.UnreadChanged(1L));
        verify(notifications, times(2)).countUnread(1L);
    }

    @Test
    void 중계에_실패하면_이_서버_연결에는_바로_보낸다() {
        NotificationRelay relay = mock(NotificationRelay.class);
        when(relay.broadcast(1L)).thenReturn(false);
        var beans = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        beans.addBean("relay", relay);
        NotificationStreamService clustered = new NotificationStreamService(notifications, beans.getBeanProvider(NotificationRelay.class));
        clustered.connect(1L);

        clustered.publishUnread(1L);

        verify(notifications, times(2)).countUnread(1L);
    }

    @Test
    void 연결이_없는_서버는_중계를_받아도_DB를_보지_않는다() {
        stream.onRelayed(new NotificationRelay.UnreadChanged(1L));

        verify(notifications, times(0)).countUnread(1L);
    }

    @Test
    void 회원당_연결_수를_넘으면_오래된_연결부터_정리한다() {
        List<SseEmitter> emitters = new ArrayList<>();
        for (int i = 0; i < Policy.NOTIFICATION_STREAM_MAX_PER_MEMBER + 2; i++) emitters.add(stream.connect(1L));

        assertThat(stream.connectionCount(1L)).isEqualTo(Policy.NOTIFICATION_STREAM_MAX_PER_MEMBER);
    }

    @Test
    void 로그아웃하면_그_회원의_연결만_닫는다() {
        when(notifications.countUnread(2L)).thenReturn(0L);
        stream.connect(1L);
        stream.connect(1L);
        stream.connect(2L);

        stream.onLogout(new LogoutSuccessEvent(
                UsernamePasswordAuthenticationToken.authenticated(loginMember(1L), null, List.of())));

        assertThat(stream.connectionCount(1L)).isZero();
        assertThat(stream.connectionCount(2L)).isEqualTo(1);
        // 닫은 연결에는 더 보내지 않는다
        stream.onCreated(new NotificationCreatedEvent(101L, 1L, "SYSTEM"));
        verify(notifications, times(2)).countUnread(1L); // 연결할 때 2번뿐
    }

    @Test
    void 세션을_끊으면_비밀번호_변경_탈퇴_정지_연결도_닫는다() {
        stream.connect(1L);

        stream.onSessionsRevoked(new MemberSessionsRevokedEvent(1L));

        assertThat(stream.connectionCount(1L)).isZero();
    }

    private static LoginMember loginMember(long memberId) {
        Member m = new Member();
        m.setMemberId(memberId);
        m.setLoginId("user" + memberId);
        m.setPassword("hash");
        m.setRole("ROLE_USER");
        m.setStatus("ACTIVE");
        return new LoginMember(m, true);
    }
}
