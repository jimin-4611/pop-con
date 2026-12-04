package com.popcon.ticketing.config;

import com.popcon.member.security.SessionJsonModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.session.data.redis.config.annotation.web.http.EnableRedisHttpSession;

/**
 * [T-18] Spring 여러 대가 같은 로그인 세션을 보도록 세션을 Redis에 저장한다.
 * NGINX가 요청을 A·B·C 중 아무 데나 보내도 로그인이 유지된다. 기본 프로필은 서버 메모리 세션 그대로다.
 * 세션 값은 JDK 직렬화가 아니라 JSON으로 저장한다 (SessionJsonModule). Redis에 쓸 수 있는 사람이
 * 임의 객체를 넣어 역직렬화를 일으키지 못하게 한다.
 * 키 공간을 JDK 직렬화 때(popcon:session)와 다르게 두어, 바꾸기 전 세션은 읽지 않고 버린다 (한 번 다시 로그인).
 */
@Configuration
@Profile({"cluster", "local-db"})
@EnableRedisHttpSession(redisNamespace = "popcon:session:json", maxInactiveIntervalInSeconds = 1800)
public class ClusterSessionConfig {

    /** Spring Session이 이 이름의 빈을 세션 값 직렬화에 쓴다 */
    @Bean
    public RedisSerializer<Object> springSessionDefaultRedisSerializer() {
        return new GenericJackson2JsonRedisSerializer(SessionJsonModule.objectMapper(getClass().getClassLoader()));
    }
}
