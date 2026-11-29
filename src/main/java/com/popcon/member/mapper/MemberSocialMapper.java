package com.popcon.member.mapper;

import com.popcon.member.domain.MemberSocial;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** [M-09] 소셜 로그인 연결 */
@Mapper
public interface MemberSocialMapper {

    MemberSocial findByProviderUser(@Param("provider") String provider,
                                    @Param("providerUserId") String providerUserId);

    int insert(MemberSocial social);

    int updateLastLogin(@Param("socialId") Long socialId,
                        @Param("providerEmail") String providerEmail,
                        @Param("now") LocalDateTime now);
}
