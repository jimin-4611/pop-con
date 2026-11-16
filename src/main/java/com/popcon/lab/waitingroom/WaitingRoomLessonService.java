package com.popcon.lab.waitingroom;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class WaitingRoomLessonService {

    private final StringRedisTemplate redis;

    public WaitingRoomLessonService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void join(String memberId, long roomid) {
        String queueKey = "study:waiting-room:" + roomid; //대기방 + 룸번호

        String sequenceKey = queueKey + ":seq"; // 그 방의 접수번호 카운터를 저장하는 이름
 
        long score = redis.opsForValue().increment(sequenceKey); 
        redis.opsForZSet().addIfAbsent(queueKey, memberId, score); //등록된 회원이 없을떄만 등록
    }

    public Long getPeopleAhead(String memberId, long roomId) {
    String queueKey = "study:waiting-room:" + roomId;

    Long rank = redis.opsForZSet().rank(queueKey, memberId);
    return rank;
}
}