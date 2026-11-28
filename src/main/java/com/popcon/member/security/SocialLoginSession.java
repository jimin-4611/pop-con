package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * [M-09] 소셜 가입·로그인 구분과 확인 대기 상태를 세션에 둔다.
 * <ul>
 *   <li>모드: 화면의 "회원가입" 탭에서 눌렀으면 SIGNUP, "로그인" 탭이면 LOGIN (/oauth2/authorization/{id}?mode=...)</li>
 *   <li>확인 대기: 가입하려는데 이미 가입된 계정, 또는 로그인하려는데 가입 안 된 계정이면
 *       바로 처리하지 않고 사용자에게 묻는다. 답을 받을 때까지 소셜 정보를 세션에만 둔다</li>
 * </ul>
 * 세션은 이 브라우저에만 묶이므로 다른 사람이 대기 상태를 가로챌 수 없다.
 */
@Component
public class SocialLoginSession {

    private static final String MODE = SocialLoginSession.class.getName() + ".MODE";
    private static final String PENDING = SocialLoginSession.class.getName() + ".PENDING";

    public enum Mode { LOGIN, SIGNUP }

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
        Mode mode = "signup".equalsIgnoreCase(raw) ? Mode.SIGNUP : "login".equalsIgnoreCase(raw) ? Mode.LOGIN : null;
        HttpSession session = request.getSession();
        if (mode == null) {
            session.removeAttribute(MODE);
        } else {
            session.setAttribute(MODE, mode);
        }
    }

    /** 소셜 서비스에서 돌아왔을 때 한 번 꺼내고 지운다 */
    public Mode takeMode() {
        HttpSession session = currentSession();
        if (session == null) return null;
        Object mode = session.getAttribute(MODE);
        session.removeAttribute(MODE);
        return mode instanceof Mode m ? m : null;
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
