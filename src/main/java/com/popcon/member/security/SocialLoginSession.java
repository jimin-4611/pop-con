package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * [M-09] 소셜 가입·로그인 구분과 확인 대기 상태를 세션에 둔다.
 * <ul>
 *   <li>모드: 화면의 "회원가입" 탭에서 눌렀으면 SIGNUP, "로그인" 탭이면 LOGIN (/oauth2/authorization/{id}?mode=...)</li>
 *   <li>[M-05] 연결: 로그인한 회원이 내 정보에서 "연결하기"를 누르면 LINK. 누른 회원 ID를 세션에 같이 둔다</li>
 *   <li>확인 대기: 가입하려는데 이미 가입된 계정, 또는 로그인하려는데 가입 안 된 계정이면
 *       바로 처리하지 않고 사용자에게 묻는다. 답을 받을 때까지 소셜 정보를 세션에만 둔다</li>
 * </ul>
 * 세션은 이 브라우저에만 묶이므로 다른 사람이 대기 상태를 가로챌 수 없다.
 */
@Component
public class SocialLoginSession {

    private static final String MODE = SocialLoginSession.class.getName() + ".MODE";
    private static final String PENDING = SocialLoginSession.class.getName() + ".PENDING";
    private static final String LINK_MEMBER = SocialLoginSession.class.getName() + ".LINK_MEMBER";

    public enum Mode { LOGIN, SIGNUP, LINK }

    public enum PendingType {
        /** 가입하려 했는데 이미 가입된 소셜 계정 → 로그인할지 묻는다 */
        ALREADY_REGISTERED,
        /** 로그인하려 했는데 가입 안 된 소셜 계정 → 가입할지 묻는다 */
        NOT_REGISTERED
    }

    public record Pending(PendingType type, SocialProfile profile, LocalDateTime expiresAt) implements Serializable {
        public boolean isExpired(LocalDateTime now) {
            return !expiresAt.isAfter(now);
        }
    }

    /** 소셜 로그인을 시작할 때 화면이 보낸 mode 값을 기억한다. 모르는 값이면 구분 없이 처리한다 */
    public void saveMode(HttpServletRequest request) {
        String raw = request.getParameter("mode");
        Mode mode = "signup".equalsIgnoreCase(raw) ? Mode.SIGNUP
                : "login".equalsIgnoreCase(raw) ? Mode.LOGIN
                : "link".equalsIgnoreCase(raw) ? Mode.LINK : null;
        HttpSession session = request.getSession();
        session.removeAttribute(LINK_MEMBER);
        // [M-05] 연결은 로그인한 회원만. 로그인 전이면 일반 로그인·가입처럼 처리한다
        Long linkMemberId = mode == Mode.LINK ? currentMemberId() : null;
        if (mode == Mode.LINK && linkMemberId == null) {
            mode = null;
        }
        if (mode == null) {
            session.removeAttribute(MODE);
        } else {
            // 세션은 JSON으로 저장되어 enum은 글자로 돌아온다. 이름으로 두고 이름으로 읽는다
            session.setAttribute(MODE, mode.name());
        }
        if (linkMemberId != null) {
            session.setAttribute(LINK_MEMBER, linkMemberId);
        }
    }

    /** 소셜 서비스에서 돌아왔을 때 한 번 꺼내고 지운다 */
    public Mode takeMode() {
        HttpSession session = currentSession();
        if (session == null) return null;
        Object mode = session.getAttribute(MODE);
        session.removeAttribute(MODE);
        if (!(mode instanceof String name)) return null;
        try {
            return Mode.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * [M-05] 연결을 시작한 회원 ID를 한 번 꺼내고 지운다. 지금 세션의 로그인 회원과 다르면 null
     * (연결 도중 다른 계정으로 로그인한 경우 엉뚱한 회원에 연결하지 않게).
     */
    public Long takeLinkMemberId() {
        HttpSession session = currentSession();
        if (session == null) return null;
        Object value = session.getAttribute(LINK_MEMBER);
        session.removeAttribute(LINK_MEMBER);
        // JSON 세션에서는 작은 숫자가 Integer로 돌아온다
        if (!(value instanceof Number number)) return null;
        Long memberId = number.longValue();
        return memberId.equals(currentMemberId()) ? memberId : null;
    }

    private static Long currentMemberId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof LoginMember member
                ? member.getMemberId() : null;
    }

    public void savePending(PendingType type, SocialProfile profile) {
        HttpSession session = currentSession();
        if (session == null) return;
        session.setAttribute(PENDING, new Pending(type, profile,
                LocalDateTime.now(Policy.ZONE).plusMinutes(Policy.SOCIAL_PENDING_MINUTES)));
    }

    /** 확인 대기 중인 것. 없거나 시간이 지났으면 null (지난 것은 지운다) */
    public Pending getPending(HttpSession session) {
        if (session == null) return null;
        Object value = session.getAttribute(PENDING);
        if (!(value instanceof Pending pending)) return null;
        if (pending.isExpired(LocalDateTime.now(Policy.ZONE))) {
            session.removeAttribute(PENDING);
            return null;
        }
        return pending;
    }

    public void clearPending(HttpSession session) {
        if (session != null) session.removeAttribute(PENDING);
    }

    private static HttpSession currentSession() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getSession(false);
        }
        return null;
    }
}
