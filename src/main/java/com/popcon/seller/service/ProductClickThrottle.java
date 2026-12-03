package com.popcon.seller.service;

import com.popcon.common.constant.Policy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * [E-03] 클릭 수 부풀리기 방지: 같은 IP가 같은 상품을 {@link Policy#PRODUCT_CLICK_DEDUP_MINUTES}분 안에 다시 눌러도 한 번만 센다.
 * Redis SET NX + 만료 한 번이라 Spring이 여러 대여도 한 번만 통과한다. 외부 페이지로 보내는 것은 막지 않는다.
 * Redis를 쓸 수 없으면 예전처럼 요청마다 센다 (집계는 DB가 기준, Redis는 빠른 판정용).
 */
@Component
public class ProductClickThrottle {

    private static final Logger log = LoggerFactory.getLogger(ProductClickThrottle.class);

    private final StringRedisTemplate redis;

    public ProductClickThrottle(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 이 IP가 이 상품을 최근에 누른 적이 없어 클릭으로 세어도 되면 true */
    public boolean shouldCount(long linkId, String clientIp) {
        if (clientIp == null || clientIp.isBlank()) {
            return true;
        }
        try {
            Boolean first = redis.opsForValue().setIfAbsent("popcon:seller:click:" + linkId + ":" + clientIp, "1",
                    Duration.ofMinutes(Policy.PRODUCT_CLICK_DEDUP_MINUTES));
            return !Boolean.FALSE.equals(first);
        } catch (RuntimeException e) {
            log.warn("[E-03] 클릭 중복 확인 실패 (Redis) - 그대로 센다: {}", e.toString());
            return true;
        }
    }
}
