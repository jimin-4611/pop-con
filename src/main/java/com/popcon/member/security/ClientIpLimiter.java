package com.popcon.member.security;

import com.popcon.common.constant.Policy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * [M-02][M-03] IP별 요청 제한 (Redis 카운터, Spring이 여러 대여도 같이 센다).
 * <ul>
 *   <li>로그인: 같은 IP의 실패가 {@link Policy#LOGIN_IP_WINDOW_MINUTES}분에 {@link Policy#LOGIN_IP_MAX_FAIL}회가 되면
 *       그 창이 끝날 때까지 로그인 시도를 받지 않는다. 계정별 잠금(5회/10분)과 별개로, 여러 계정을 번갈아 대입하는 경우를 막는다</li>
 *   <li>아이디 찾기·비밀번호 재설정 메일 요청: 같은 IP에서 {@link Policy#RECOVERY_IP_WINDOW_MINUTES}분에
 *       {@link Policy#RECOVERY_IP_MAX_REQUESTS}회까지</li>
 * </ul>
 * IP는 request.getRemoteAddr() (cluster 프로필은 forward-headers-strategy로 NGINX가 넘긴 원래 IP).
 * Redis를 쓸 수 없으면 제한하지 않는다 (로그인이 통째로 막히지 않게).
 */
@Component
public class ClientIpLimiter {

    private static final Logger log = LoggerFactory.getLogger(ClientIpLimiter.class);
    private static final String LOGIN_FAIL_KEY = "popcon:member:login-fail-ip:";
    private static final String RECOVERY_KEY = "popcon:member:recovery-ip:";

    private final StringRedisTemplate redis;

    public ClientIpLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 이 IP의 로그인 실패가 한도에 찼으면 true. 로그인 시도 전에 본다 */
    public boolean isLoginBlocked(String ip) {
        if (ip == null || ip.isBlank()) {
            return false;
        }
        try {
            String count = redis.opsForValue().get(LOGIN_FAIL_KEY + ip);
            return count != null && Long.parseLong(count) >= Policy.LOGIN_IP_MAX_FAIL;
        } catch (RuntimeException e) {
            log.warn("[M-02] IP별 로그인 제한을 확인하지 못했습니다 (Redis) - 제한 없이 진행: {}", e.toString());
            return false;
        }
    }

    /** 로그인 실패 1회를 센다 (없는 아이디·틀린 비밀번호·잠긴 계정 모두) */
    public void recordLoginFailure(String ip) {
        if (ip == null || ip.isBlank()) {
            return;
        }
        try {
            increment(LOGIN_FAIL_KEY + ip, Duration.ofMinutes(Policy.LOGIN_IP_WINDOW_MINUTES));
        } catch (RuntimeException e) {
            log.warn("[M-02] IP별 로그인 실패를 세지 못했습니다 (Redis): {}", e.toString());
        }
    }

    /** 아이디 찾기·재설정 메일 요청 1회를 세고, 한도 안이면 true */
    public boolean tryAcquireRecovery(String ip) {
        if (ip == null || ip.isBlank()) {
            return true;
        }
        try {
            return increment(RECOVERY_KEY + ip, Duration.ofMinutes(Policy.RECOVERY_IP_WINDOW_MINUTES))
                    <= Policy.RECOVERY_IP_MAX_REQUESTS;
        } catch (RuntimeException e) {
            log.warn("[M-03] IP별 계정 찾기 제한을 확인하지 못했습니다 (Redis) - 제한 없이 진행: {}", e.toString());
            return true;
        }
    }

    /** 첫 증가 때만 만료 시간을 건다 (고정 창) */
    private long increment(String key, Duration window) {
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, window);
        }
        return count == null ? 0 : count;
    }

    /** 화면에 보여 줄 문구 (로그인) */
    public static String loginBlockedMessage() {
        return "이 네트워크에서 로그인 실패가 너무 많았어요. " + Policy.LOGIN_IP_WINDOW_MINUTES + "분쯤 뒤에 다시 시도해 주세요.";
    }

    /** 화면에 보여 줄 문구 (아이디 찾기·비밀번호 재설정) */
    public static String recoveryBlockedMessage() {
        return "요청이 너무 많았어요. " + Policy.RECOVERY_IP_WINDOW_MINUTES + "분쯤 뒤에 다시 시도해 주세요.";
    }
}
