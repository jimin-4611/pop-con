package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * [A-03] 관계자 신청 승인·반려.
 * 승인하면 신청한 유형이 member_partner_type에 들어가고 회원 권한이 ROLE_PARTNER가 된다.
 * 두 관리자가 동시에 처리해도 PENDING 조건부 UPDATE 한 번만 성공한다.
 * TODO(확인 필요): 기능설계서 A-03을 보지 못하고 DDL 기준으로 만들었다. 아래는 설계서로 확인할 것.
 *  - 신청한 유형을 전부 승인한다 (일부 유형만 승인하는 기능 없음).
 *  - 승인·반려 알림(메일)은 보내지 않는다.
 *  - 승인된 회원은 다시 로그인해야 세션 권한이 ROLE_PARTNER로 바뀐다.
 */
@Service
public class PartnerRequestService {

    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");

    private final PartnerRequestMapper requestMapper;
    private final MemberMapper memberMapper;
    private final AdminGuard adminGuard;

    public PartnerRequestService(PartnerRequestMapper requestMapper, MemberMapper memberMapper,
                                 AdminGuard adminGuard) {
        this.requestMapper = requestMapper;
        this.memberMapper = memberMapper;
        this.adminGuard = adminGuard;
    }

    public PageResponse<PartnerRequestRow> findRequests(String status, PageRequest page) {
        String s = status != null && STATUSES.contains(status) ? status : null;
        return new PageResponse<>(requestMapper.findPage(s, page), requestMapper.countPage(s), page);
    }

    @Transactional
    public void approve(Long requestId, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        PartnerRequestRow request = requirePending(requestId);
        if (requestMapper.countRequestedTypes(requestId) == 0) {
            throw new AdminActionException(HttpStatus.CONFLICT, "신청한 관계자 유형이 없어 승인할 수 없습니다.");
        }
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        if (requestMapper.updateApproved(requestId, adminId, now) == 0) {
            throw alreadyReviewed();
        }
        requestMapper.insertApprovedTypes(requestId, now);
        memberMapper.updateRoleToPartner(request.getMemberId());
    }

    @Transactional
    public void reject(Long requestId, String reason, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        requirePending(requestId);
        if (requestMapper.updateRejected(requestId, adminId, trimmed, LocalDateTime.now(Policy.ZONE)) == 0) {
            throw alreadyReviewed();
        }
    }

    private PartnerRequestRow requirePending(Long requestId) {
        PartnerRequestRow request = requestMapper.findById(requestId);
        if (request == null) {
            throw new AdminActionException(HttpStatus.NOT_FOUND, "신청을 찾을 수 없습니다.");
        }
        if (!"PENDING".equals(request.getStatus())) {
            throw alreadyReviewed();
        }
        return request;
    }

    private static AdminActionException alreadyReviewed() {
        return new AdminActionException(HttpStatus.CONFLICT, "이미 처리된 신청입니다.");
    }
}
