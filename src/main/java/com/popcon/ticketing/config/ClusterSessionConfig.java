package com.popcon.ticketing.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;

/**
 * [T-18] Spring 여러 대가 같은 로그인 세션을 보도록 세션을 Redis에 저장한다.
 * NGINX가 요청을 A·B·C 중 아무 데나 보내도 로그인이 유지된다. 기본 프로필은 서버 메모리 세션 그대로다.
 */
@Configuration
@Profile({"cluster", "local-db"})
@EnableRedisHttpSession(redisNamespace = "popcon:session", maxInactiveIntervalInSeconds = 1800)
public class ClusterSessionConfig {
}
