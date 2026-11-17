package com.popcon.member.mapper;

import com.popcon.member.domain.EmailVerification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface EmailVerificationMapper {

    EmailVerification findByToken(String token);

    int insert(EmailVerification verification);

    /** 가장 최근 발급 시각 (재발송 간격 검사용). 없으면 null */
    LocalDateTime findLatestCreatedAt(@Param("memberId") Long memberId, @Param("purpose") String purpose);

    /**
     * 토큰 사용 처리. 아직 안 썼고 만료 전일 때만 1행이 바뀐다.
     * 같은 링크를 동시에 두 번 눌러도 한 번만 성공한다.
     */
    int markUsed(@Param("verificationId") Long verificationId, @Param("now") LocalDateTime now);

    /** 아직 안 쓴 같은 용도의 토큰을 모두 만료시킨다 (재발송·이메일 변경 시) */
    int expireUnused(@Param("memberId") Long memberId, @Param("purpose") String purpose,
                     @Param("now") LocalDateTime now);
}
