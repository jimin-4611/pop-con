package com.popcon.upload.repository;

import com.popcon.common.constant.Policy;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/** [공통] 이미지 업로드 수를 Redis로 센다. 회원당 1시간 고정 창 (SeatMapAiRateRepository와 같은 방식) */
@Repository
public class ImageUploadRateRepository {
    private static final long WINDOW_MILLIS = Duration.ofHours(1).toMillis();

    private final StringRedisTemplate redis;

    public ImageUploadRateRepository(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public boolean tryAcquire(long memberId, long nowMillis) {
        String key = "popcon:upload:image-rate:" + memberId + ":" + nowMillis / WINDOW_MILLIS;
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            redis.expire(key, Duration.ofMillis(WINDOW_MILLIS).plusMinutes(1));
        }
        return count != null && count <= Policy.UPLOAD_IMAGES_PER_HOUR;
    }
}
