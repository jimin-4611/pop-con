package com.popcon.member.mapper;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.domain.Member;
import com.popcon.member.dto.AdminMemberRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface MemberMapper {

    Member findById(Long memberId);

    Member findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    boolean existsByEmail(String email);

    int insert(Member member);

    /** [M-09] 소셜 가입. 비밀번호 없음, 이메일 인증 여부는 소셜 서비스가 확인한 값 */
    int insertSocial(Member member);

    /** [M-09] 소셜 가입 회원의 추가 정보 저장. 비밀번호 없는 회원만. 0행이면 대상이 아니다 */
    int updateSocialProfile(Member member);

    /** [M-10] 이메일 인증 완료 */
    int updateEmailVerified(Long memberId);

    /** 로그인 성공: 실패 횟수·잠금 초기화 */
    int updateLoginSuccess(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    /** 로그인 실패: 실패 횟수 +1, 기준 도달 시 잠금. 잠긴 동안은 갱신하지 않는다. */
    int updateLoginFailure(@Param("loginId") String loginId,
                           @Param("now") LocalDateTime now,
                           @Param("maxFail") int maxFail,
                           @Param("lockUntil") LocalDateTime lockUntil);

    /** [A-02] 관리자 회원 목록. status·role·keyword는 null이면 조건에서 뺀다 */
    List<AdminMemberRow> findAdminPage(@Param("status") String status,
                                       @Param("role") String role,
                                       @Param("keyword") String keyword,
                                       @Param("page") PageRequest page);

    long countAdminPage(@Param("status") String status,
                        @Param("role") String role,
                        @Param("keyword") String keyword);

    /** [A-02] 정지: ACTIVE인 비관리자만. 0행이면 대상이 아니다 */
    int updateSuspended(Long memberId);

    /** [A-02] 정지 해제: SUSPENDED만. 0행이면 대상이 아니다 */
    int updateReleased(Long memberId);

    /** [A-03] 관계자 승인: ROLE_USER만 ROLE_PARTNER로 올린다 (관리자·기존 관계자는 그대로) */
    int updateRoleToPartner(Long memberId);
}
