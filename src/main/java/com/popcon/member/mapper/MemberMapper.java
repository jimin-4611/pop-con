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

    /** [A-02] 계정 상태만 읽는다 (정지 회원 확인용. 로그인한 쓰기 요청마다 불리므로 전체 컬럼을 읽지 않는다). 없으면 null */
    String findStatusById(Long memberId);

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

    // ---------------------------------------------------------------
    // [M-03] 아이디 찾기·비밀번호 재설정, [M-05] 내 정보·탈퇴
    // ---------------------------------------------------------------

    /** 탈퇴하지 않은 회원을 이메일로 찾는다 (이메일은 UNIQUE). 없으면 null */
    Member findActiveByEmail(String email);

    /**
     * 비밀번호 저장. 비밀번호가 있는(소셜 전용이 아닌) 탈퇴 안 한 회원만.
     * 로그인 잠금·실패 횟수도 함께 푼다. 0행이면 대상이 아니다.
     */
    int updatePassword(@Param("memberId") Long memberId, @Param("password") String password);

    /** 닉네임·휴대폰·마케팅 수신 동의 저장. 탈퇴 안 한 회원만 */
    int updateProfile(@Param("memberId") Long memberId, @Param("nickname") String nickname,
                      @Param("phone") String phone, @Param("marketingAgreed") boolean marketingAgreed);

    /** 이메일 변경. 다시 인증해야 하므로 email_verified = 0. UNIQUE 위반은 DuplicateKeyException */
    int updateEmail(@Param("memberId") Long memberId, @Param("email") String email);

    /**
     * 탈퇴: status = WITHDRAWN, 개인정보 컬럼은 NULL (DDL 주석 "탈퇴 시 NULL").
     * ACTIVE 회원만 (정지 회원은 탈퇴로 제재를 피하지 못하게). 0행이면 대상이 아니다.
     */
    int updateWithdrawn(@Param("memberId") Long memberId, @Param("nickname") String nickname,
                        @Param("now") LocalDateTime now);

    /** 아직 끝나지 않은 행사의 사용 가능·양도 중 티켓 수 (탈퇴 차단 판단) */
    int countUpcomingTickets(@Param("memberId") Long memberId, @Param("now") LocalDateTime now);

    /** 받는 사람으로 수락 대기·결제 중인 양도 수 (탈퇴 차단 판단) */
    int countActiveIncomingTransfers(@Param("memberId") Long memberId);

    /** 이 회원에게 이 종류의 메일을 마지막으로 넣은 시각 (메일 폭탄 방지). 없으면 null */
    LocalDateTime findLatestMailCreatedAt(@Param("memberId") Long memberId, @Param("mailType") String mailType);
}
