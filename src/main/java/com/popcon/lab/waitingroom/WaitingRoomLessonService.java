package com.popcon.lab.waitingroom;

import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.popcon.lab.waitingroom.dto.WaitingStatus;

@Service
public class WaitingRoomLessonService {

    private final StringRedisTemplate redis;

    public WaitingRoomLessonService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void join(String memberId, long roomid) {
        if (hasadmit(memberId, roomid)) {
            return;
        }
        String queueKey = "study:waiting-room:" + roomid; //대기방 + 룸번호

        String sequenceKey = queueKey + ":seq"; // 그 방의 접수번호 카운터를 저장하는 이름
 
        long score = redis.opsForValue().increment(sequenceKey); 
        redis.opsForZSet().addIfAbsent(queueKey, memberId, score); //등록된 회원이 없을떄만 등록
    }

    public WaitingStatus getPeopleAhead(String memberId, long roomId) { //브라우저가 주기적으로 조회

    if(hasadmit(memberId, roomId)){
        return new WaitingStatus("ADMITTED", null, null);
    }

    String queueKey = "study:waiting-room:" + roomId;
    Long rank = redis.opsForZSet().rank(queueKey, memberId);

    if (rank == null) {
        if (hasadmit(memberId, roomId)) {
            return new WaitingStatus("ADMITTED", null, null);
        }
        return new WaitingStatus("IDLE", null, null); // 현재 줄에 없으면 빈 리스트
    }

    if (rank < 10) {
        return new WaitingStatus("WAITING", rank, 5);
    }

    if (rank < 100) {
        return new WaitingStatus("WAITING", rank, 10);
    }
    return new WaitingStatus("WAITING", rank, 20);
}
    public String findmember(long roomId){

        String queueKey = "study:waiting-room:" + roomId;
        Set<String> members = redis.opsForZSet().range(queueKey, 0, 0); //0번에서 0번까지 1번쨰 회원 가져오기

        if (members == null || members.isEmpty()) {
        return null;
    }

    return members.iterator().next(); //멤버 이름을 꺼냄
    }

    public String settoken(long roomId){
        String memberId = findmember(roomId);
        if (memberId == null) {
        return null;
    }
        String entryKey = "study:entry:" + roomId + ":" + memberId;

        String token = UUID.randomUUID().toString();//토큰 랜덤발급 

        Boolean saved = redis.opsForValue().setIfAbsent(entryKey, token ,Duration.ofMinutes(10));
        //레디스 세션서버에 토큰 저장 만료시간 까지 
        if(Boolean.TRUE.equals(saved)){
             String queueKey = "study:waiting-room:" + roomId;
            redis.opsForZSet().remove(queueKey, memberId);//앞자리 사용자 제거 
            return token;
        }
        return null;

    }

    public int admitUpTo(long roomId , int maxPeople){ //1회차에 roomid에 maxpeople 만큼
        int admited = 0;

        while (admited < maxPeople) {
        String token = settoken(roomId);
        if (token == null) {
            break;
        }
        admited++;
    }
    return admited;

    }
    
    public int accessPeople(long roomId, int countpeople){
        int admited = 0;
        for(int i= 0; i< countpeople; i++){
            String token = settoken(roomId);
        }
        return admited;
    }

    public boolean hasadmit(String memberId , long roomId){
        String entryKey = "study:entry:" + roomId + ":" + memberId; // 엔트리에 룸아이다와 멤버아이디를 전달
        String token = redis.opsForValue().get(entryKey); //토큰값이있는지 확인

        return token != null;
    }

}
