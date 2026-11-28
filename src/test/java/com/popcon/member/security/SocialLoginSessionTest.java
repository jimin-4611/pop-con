package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import com.popcon.member.security.SocialLoginSession.Mode;
import com.popcon.member.security.SocialLoginSession.Pending;
import com.popcon.member.security.SocialLoginSession.PendingType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** [M-09] 소셜 가입·로그인 구분과 확인 대기 */
class SocialLoginSessionTest {

    private final SocialLoginSession socialSession = new SocialLoginSession();
    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void 시작할_때_보낸_mode를_돌아왔을_때_한_번만_꺼낸다() {
        request.setParameter("mode", "signup");
        socialSession.saveMode(request);

        assertThat(socialSession.takeMode()).isEqualTo(Mode.SIGNUP);
        assertThat(socialSession.takeMode()).isNull();
    }

    @Test
    void 모르는_mode는_구분_없이_처리한다() {
        request.setParameter("mode", "hack");
        socialSession.saveMode(request);

        assertThat(socialSession.takeMode()).isNull();
    }

    @Test
    void 확인_대기는_저장한_세션에서_읽고_지울_수_있다() {
        request.getSession();
        SocialProfile profile = new SocialProfile("KAKAO", "1", null, false, null, "닉");
        socialSession.savePending(PendingType.ALREADY_REGISTERED, profile);

        Pending pending = socialSession.getPending(request.getSession(false));
        assertThat(pending.type()).isEqualTo(PendingType.ALREADY_REGISTERED);
        assertThat(pending.profile()).isEqualTo(profile);

        socialSession.clearPending(request.getSession(false));
        assertThat(socialSession.getPending(request.getSession(false))).isNull();
    }

    @Test
    void 시간이_지난_확인_대기는_없는_것으로_본다() {
        Pending old = new Pending(PendingType.NOT_REGISTERED,
                new SocialProfile("NAVER", "n", null, false, null, null),
                LocalDateTime.now(Policy.ZONE).minusSeconds(1));
        request.getSession().setAttribute(SocialLoginSession.class.getName() + ".PENDING", old);

        assertThat(socialSession.getPending(request.getSession(false))).isNull();
    }
}
