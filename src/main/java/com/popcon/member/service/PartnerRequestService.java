package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.dto.SignupForm.OrganizerApplication;
import com.popcon.member.mapper.MemberMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import com.popcon.member.security.SessionEpochService;
import com.popcon.notification.service.ActivityNotifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 관계자 전환 신청.
 * <ul>
 *   <li>[M-08] 신청: 행사 주최사로 가입하면 가입 트랜잭션 안에서 신청(PENDING)을 만든다.
 *       신청만으로는 권한이 바뀌지 않아, 승인 전까지는 ROLE_USER(일반 회원 기능만)다.</li>
 *   <li>[A-03] 승인·반려: 승인하면 신청한 유형이 member_partner_type에 들어가고 회원 권한이 ROLE_PARTNER가 된다.
 *       두 관리자가 동시에 처리해도 PENDING 조건부 UPDATE 한 번만 성공한다.</li>
 * </ul>
 * TODO(확인 필요): 기능설계서 A-03으로 확인할 것.
 *  - 신청한 유형을 전부 승인한다 (일부 유형만 승인하는 기능 없음).
 *  - 승인·반려 메일(PARTNER_APPROVED / PARTNER_REJECTED)은 보내지 않는다. [N-03] 알림함 알림만 커밋 후 남긴다.
 *  - 승인된 회원은 다시 로그인해야 세션 권한이 ROLE_PARTNER로 바뀐다.
 *    승인(권한 변경) 전에 로그인해 둔 세션은 커밋 뒤 끊는다 (SessionEpochService).
 */
@Service
public class PartnerRequestService {

    private static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");

    private final PartnerRequestMapper requestMapper;
    private final MemberMapper memberMapper;
    private final AdminGuard adminGuard;
    private final ActivityNotifier notifier;
    private final SessionEpochService sessionEpochs;

    public PartnerRequestService(PartnerRequestMapper requestMapper, MemberMapper memberMapper,
                                 AdminGuard adminGuard, ActivityNotifier notifier,
                                 SessionEpochService sessionEpochs) {
        this.requestMapper = requestMapper;
        this.memberMapper = memberMapper;
        this.adminGuard = adminGuard;
        this.notifier = notifier;
        this.sessionEpochs = sessionEpochs;
    }

    // ===== [M-08] 신청 =====

    /**
     * 행사 주최사 신청 (가입 트랜잭션 안에서 부른다).
     *
     * @throws AlreadyPendingException 이미 대기 중인 신청이 있으면
     */
    @Transactional
    public Long applyOrganizer(Long memberId, OrganizerApplication app) {
        PartnerRequest request = new PartnerRequest();
        request.setMemberId(memberId);
        request.setOrganization(app.getOrganization().trim());
        request.setManagerName(app.getManagerName().trim());
        request.setContactEmail(app.getContactEmail().trim().toLowerCase());
        request.setContact(app.getContact().trim());
        request.setPlannedEventName(blankToNull(app.getPlannedEventName()));
        request.setExpectedDailyVisitors(app.getExpectedDailyVisitors());
        request.setIntroduction(app.getIntroduction().trim());
        request.setBizNo(null); // 사업자등록번호 칸은 화면에서 비활성
        request.setPrivacyAgreedAt(LocalDateTime.now(Policy.ZONE).withNano(0));
        try {
            requestMapper.insert(request);
        } catch (DuplicateKeyException e) {
            throw new AlreadyPendingException();
        }
        requestMapper.insertType(request.getRequestId(), PartnerRequest.TYPE_ORGANIZER);
        return request.getRequestId();
    }

    /** 가장 최근 신청 (없으면 null) */
    public PartnerRequest findLatest(Long memberId) {
        return requestMapper.findLatestByMemberId(memberId);
    }

    // ===== [A-03] 관리자 승인·반려 =====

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
        // 권한이 바뀌었으니 예전 권한(ROLE_USER)이 담긴 세션은 커밋 뒤 끊는다
        sessionEpochs.revokeAfterCommit(request.getMemberId());
        notifier.partnerApproved(request.getMemberId()); // [N-03] 커밋 후 알림
    }

    @Transactional
    public void reject(Long requestId, String reason, Long adminId) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        PartnerRequestRow request = requirePending(requestId);
        if (requestMapper.updateRejected(requestId, adminId, trimmed, LocalDateTime.now(Policy.ZONE)) == 0) {
            throw alreadyReviewed();
        }
        notifier.partnerRejected(request.getMemberId(), trimmed); // [N-03] 커밋 후 알림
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

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    public static class AlreadyPendingException extends RuntimeException {
        public AlreadyPendingException() {
            super("이미 심사 중인 관계자 신청이 있습니다.");
        }
    }
}
