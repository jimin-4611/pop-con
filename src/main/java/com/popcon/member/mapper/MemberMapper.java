package com.popcon.member.mapper;

import com.popcon.member.domain.Member;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

@Mapper
public interface MemberMapper {

    Member findById(Long memberId);

    Member findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    boolean existsByEmail(String email);

    int insert(Member member);

    /** [M-10] 이메일 인증 완료 */
    int updateEmailVerified(Long memberId);

    /** 로그인 성공: 실패 횟수·잠금 초기화 */
    int updateLoginSuccess(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    /** 로그인 실패: 실패 횟수 +1, 기준 도달 시 잠금. 잠긴 동안은 갱신하지 않는다. */
    int updateLoginFailure(@Param("loginId") String loginId,
                           @Param("now") LocalDateTime now,
                           @Param("maxFail") int maxFail,
                           @Param("lockUntil") LocalDateTime lockUntil);
}
