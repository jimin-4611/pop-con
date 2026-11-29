package com.popcon.member.mapper;

import com.popcon.member.domain.MemberSocial;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** [M-09] 소셜 로그인 연결 */
@Mapper
public interface MemberSocialMapper {

    MemberSocial findByProviderUser(@Param("provider") String provider,
                                    @Param("providerUserId") String providerUserId);

    int insert(MemberSocial social);

    int updateLastLogin(@Param("socialId") Long socialId,
                        @Param("providerEmail") String providerEmail,
                        @Param("now") LocalDateTime now);

    /** [M-05] 내 정보: 이 회원에게 연결된 소셜 계정 (provider 순) */
    List<MemberSocial> findByMemberId(@Param("memberId") Long memberId);

    /** [M-05] 연결 해제. 0행이면 연결돼 있지 않았다 */
    int deleteByMemberAndProvider(@Param("memberId") Long memberId, @Param("provider") String provider);

    /** [M-05] 탈퇴: 연결을 모두 지워 같은 소셜 계정으로 다시 가입할 수 있게 한다 */
    int deleteByMemberId(@Param("memberId") Long memberId);
}
