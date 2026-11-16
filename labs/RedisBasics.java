package com.popcon.lab;

import java.time.Duration;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@Profile("redis-basics")
public class RedisBasics implements ApplicationRunner {

    private final StringRedisTemplate redis;

    public RedisBasics(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void run(ApplicationArguments args) {
        String key = "study:spring:B4";
        
        redis.opsForValue().set(key, "user-a", Duration.ofSeconds(60));
        String value = redis.opsForValue().get(key);

        System.out.println("Redis에서 읽은 값 = " + value);
    }
}