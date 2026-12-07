package com.popcon.member.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.domain.Member;
import com.popcon.member.dto.AdminMemberRow;
import com.popcon.member.dto.SuspensionHistoryRow;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.MemberSuspensionMapper;
import com.popcon.member.security.SessionEpochService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * [A-02] 회원 목록, 계정 정지·해제. 정지·해제는 사유와 함께 member_suspension에 이력을 남긴다.
 * TODO(확인 필요): 기능설계서 A-02를 보지 못하고 DDL 기준으로 만들었다. 아래는 설계서로 확인할 것.
 *  - 관리자 계정은 정지할 수 없게 했다 (본인 포함).
 *  - 정지·해제 알림(메일)은 보내지 않는다.
 */
@Service
public class MemberSuspensionService {

    private static final Set<String> STATUSES = Set.of("ACTIVE", "SUSPENDED", "WITHDRAWN");
    private static final Set<String> ROLES = Set.of("ROLE_USER", "ROLE_PARTNER", "ROLE_ADMIN");

    private final MemberMapper memberMapper;
    private final MemberSuspensionMapper suspensionMapper;
    private final AdminGuard adminGuard;
    private final SessionEpochService sessionEpochs;

    public MemberSuspensionService(MemberMapper memberMapper, MemberSuspensionMapper suspensionMapper,
                                   AdminGuard adminGuard, SessionEpochService sessionEpochs) {
        this.memberMapper = memberMapper;
        this.suspensionMapper = suspensionMapper;
        this.adminGuard = adminGuard;
        this.sessionEpochs = sessionEpochs;
    }

    public static final String INVALID_STATUS_MESSAGE = "회원 상태는 ACTIVE, SUSPENDED, WITHDRAWN 중 하나로 골라 주세요.";
    public static final String INVALID_ROLE_MESSAGE = "권한은 ROLE_USER, ROLE_PARTNER, ROLE_ADMIN 중 하나로 골라 주세요.";

    /** status·role이 비면 전체, 모르는 값이면 400 (BBE-12, 티켓팅 심사 목록과 같게) */
    public PageResponse<AdminMemberRow> findMembers(String status, String role, String keyword, PageRequest page) {
        String s = filterValue(status, STATUSES, INVALID_STATUS_MESSAGE);
        String r = filterValue(role, ROLES, INVALID_ROLE_MESSAGE);
        String k = keyword == null || keyword.isBlank() ? null : keyword.trim();
        return new PageResponse<>(memberMapper.findAdminPage(s, r, k, page), memberMapper.countAdminPage(s, r, k), page);
    }

    private static String filterValue(String value, Set<String> allowed, String message) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String v = value.trim();
        if (!allowed.contains(v)) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, message);
        }
        return v;
    }

    public List<SuspensionHistoryRow> findHistory(Long memberId) {
        return suspensionMapper.findByMemberId(memberId);
    }

    @Transactional
    public void suspend(Long memberId, String reason, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        if (memberMapper.updateSuspended(memberId) == 0) {
            Member member = requireMember(memberId);
            if ("ROLE_ADMIN".equals(member.getRole())) {
                throw new AdminActionException(HttpStatus.CONFLICT, "관리자 계정은 정지할 수 없습니다.");
            }
            throw new AdminActionException(HttpStatus.CONFLICT,
                    "SUSPENDED".equals(member.getStatus()) ? "이미 정지된 회원입니다." : "정지할 수 없는 상태의 회원입니다.");
        }
        suspensionMapper.insert(memberId, "SUSPEND", trimmed, adminId);
        // 정지 전에 로그인해 둔 세션(정지 전 권한이 담겨 있다)은 커밋 뒤 끊는다. 다시 로그인하면 제한 모드로 들어온다
        sessionEpochs.revokeAfterCommit(memberId);
    }

    @Transactional
    public void release(Long memberId, String reason, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        if (memberMapper.updateReleased(memberId) == 0) {
            requireMember(memberId);
            throw new AdminActionException(HttpStatus.CONFLICT, "정지 상태가 아닌 회원입니다.");
        }
        suspensionMapper.insert(memberId, "RELEASE", trimmed, adminId);
    }

    private Member requireMember(Long memberId) {
        Member member = memberMapper.findById(memberId);
        if (member == null) {
            throw new AdminActionException(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다.");
        }
        return member;
    }
}
