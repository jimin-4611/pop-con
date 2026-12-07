package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.domain.Member;
import com.popcon.member.domain.PartnerRequest;
import com.popcon.member.dto.MyInfoDtos.MyPartnerRequest;
import com.popcon.member.dto.MyInfoDtos.MyPartnerStatus;
import com.popcon.member.dto.PartnerRequestRow;
import com.popcon.member.dto.PartnerTypeRow;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 관계자 전환 신청.
 * <ul>
 *   <li>[M-08] 신청: 행사 주최사로 가입하면 가입 트랜잭션 안에서 신청(PENDING)을 만든다.
 *       신청만으로는 권한이 바뀌지 않아, 승인 전까지는 ROLE_USER(일반 회원 기능만)다.</li>
 *   <li>[M-08] 내 정보에서 신청: 가입한 회원도 ORGANIZER / STAY / SELLER 중 아직 없는 유형을 신청한다.
 *       반려된 뒤 다시 신청할 수 있고, 관계자는 유형을 더할 수 있다. 심사 중인 신청은 한 번에 하나
 *       (uk_partner_request_pending). 정지 회원과 관리자는 신청하지 않는다.</li>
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

    /** 신청할 수 있는 관계자 유형 (AGENTS.md 7장), 화면에 보여 줄 순서 */
    public static final List<String> TYPES =
            List.of(PartnerRequest.TYPE_ORGANIZER, PartnerRequest.TYPE_STAY, PartnerRequest.TYPE_SELLER);
    private static final Map<String, String> TYPE_LABELS = Map.of(
            PartnerRequest.TYPE_ORGANIZER, "행사 주최",
            PartnerRequest.TYPE_STAY, "숙소",
            PartnerRequest.TYPE_SELLER, "판매처");

    public static final String INVALID_STATUS_MESSAGE = "신청 상태는 PENDING, APPROVED, REJECTED 중 하나로 골라 주세요.";
    static final String PENDING_MESSAGE = "이미 심사 중인 관계자 신청이 있어요. 결과가 나온 뒤에 다시 신청해 주세요.";
    static final String SUSPENDED_MESSAGE = "이용이 제한된 계정은 관계자 신청을 할 수 없어요.";
    static final String ADMIN_MESSAGE = "관리자 계정은 관계자 신청을 할 수 없어요.";
    static final String ALL_TYPES_MESSAGE = "모든 관계자 유형을 이미 승인받았어요.";
    static final String NO_TYPE_MESSAGE = "신청할 관계자 유형을 하나 이상 골라 주세요.";
    static final String UNKNOWN_TYPE_MESSAGE = "관계자 유형은 행사 주최(ORGANIZER), 숙소(STAY), 판매처(SELLER) 중에서 골라 주세요.";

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
        try {
            return insertRequest(memberId, app, List.of(PartnerRequest.TYPE_ORGANIZER));
        } catch (DuplicateKeyException e) {
            throw new AlreadyPendingException();
        }
    }

    /**
     * [M-08] 내 정보에서 관계자 신청. 가입한 회원(ROLE_USER)·반려된 회원·유형을 더하려는 관계자가 쓴다.
     * 승인·반려는 가입 때 신청과 같은 관리자 흐름(A-03)을 탄다.
     *
     * @throws MyAccountException 정지·관리자 403, 유형 오류 400, 심사 중 신청이 있거나 이미 가진 유형이면 409
     */
    @Transactional
    public MyPartnerStatus apply(long memberId, List<String> types, OrganizerApplication app) {
        Member member = requireMember(memberId);
        MyAccountException blocked = roleOrStatusBlock(member);
        if (blocked != null) {
            throw blocked;
        }
        List<String> requested = normalizeTypes(types);
        PartnerRequest latest = requestMapper.findLatestByMemberId(memberId);
        if (latest != null && PartnerRequest.PENDING.equals(latest.getStatus())) {
            throw new MyAccountException(HttpStatus.CONFLICT, PENDING_MESSAGE);
        }
        Set<String> owned = approvedTypeCodes(memberId);
        List<String> already = requested.stream().filter(owned::contains).toList();
        if (!already.isEmpty()) {
            throw new MyAccountException(HttpStatus.CONFLICT, "types", "이미 승인받은 유형이에요: "
                    + already.stream().map(TYPE_LABELS::get).collect(Collectors.joining(", "))
                    + ". 아직 없는 유형만 신청해 주세요.");
        }
        try {
            insertRequest(memberId, app, requested);
        } catch (DuplicateKeyException e) {
            // 같은 회원의 신청이 동시에 들어와 다른 요청이 먼저 PENDING을 만들었다 (uk_partner_request_pending)
            throw new MyAccountException(HttpStatus.CONFLICT, PENDING_MESSAGE);
        }
        return myStatus(memberId);
    }

    /** [M-08] 내 관계자 신청 현황: 승인받은 유형, 더 신청할 수 있는 유형, 가장 최근 신청 */
    public MyPartnerStatus myStatus(long memberId) {
        Member member = requireMember(memberId);
        List<PartnerTypeRow> approved = requestMapper.findApprovedTypes(memberId);
        Set<String> owned = approved.stream().map(PartnerTypeRow::getPartnerType).collect(Collectors.toSet());
        List<String> requestable = TYPES.stream().filter(t -> !owned.contains(t)).toList();
        PartnerRequest latest = requestMapper.findLatestByMemberId(memberId);

        MyAccountException blocked = roleOrStatusBlock(member);
        String blockedReason = blocked != null ? blocked.getMessage()
                : latest != null && PartnerRequest.PENDING.equals(latest.getStatus()) ? PENDING_MESSAGE
                : requestable.isEmpty() ? ALL_TYPES_MESSAGE
                : null;
        MyPartnerRequest latestView = latest == null ? null : new MyPartnerRequest(latest.getRequestId(),
                latest.getStatus(), requestMapper.findTypesByRequestId(latest.getRequestId()),
                latest.getRejectReason(), latest.getCreatedAt(), latest.getReviewedAt(),
                latest.getOrganization(), latest.getManagerName(), latest.getContactEmail(), latest.getContact(),
                latest.getPlannedEventName(), latest.getExpectedDailyVisitors(), latest.getIntroduction());
        return new MyPartnerStatus(approved, requestable, blockedReason == null, blockedReason, latestView);
    }

    /** 신청 저장 (PENDING) + 신청 유형. 대기 중 신청이 이미 있으면 DuplicateKeyException */
    private Long insertRequest(Long memberId, OrganizerApplication app, List<String> types) {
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
        requestMapper.insert(request);
        for (String type : types) {
            requestMapper.insertType(request.getRequestId(), type);
        }
        return request.getRequestId();
    }

    private Member requireMember(long memberId) {
        Member member = memberMapper.findById(memberId);
        if (member == null || "WITHDRAWN".equals(member.getStatus())) {
            throw new MyAccountException(HttpStatus.UNAUTHORIZED, "로그인이 필요해요.");
        }
        return member;
    }

    /** 정지 회원·관리자는 신청하지 않는다. 신청할 수 있으면 null */
    private static MyAccountException roleOrStatusBlock(Member member) {
        if (!"ACTIVE".equals(member.getStatus())) {
            return new MyAccountException(HttpStatus.FORBIDDEN, SUSPENDED_MESSAGE);
        }
        if ("ROLE_ADMIN".equals(member.getRole())) {
            return new MyAccountException(HttpStatus.FORBIDDEN, ADMIN_MESSAGE);
        }
        return null;
    }

    /** 빈 값·모르는 유형은 400. 중복은 하나로, 순서는 TYPES 순 */
    private static List<String> normalizeTypes(List<String> types) {
        if (types == null || types.isEmpty()) {
            throw new MyAccountException(HttpStatus.BAD_REQUEST, "types", NO_TYPE_MESSAGE);
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String type : types) {
            if (type == null || !TYPES.contains(type)) {
                throw new MyAccountException(HttpStatus.BAD_REQUEST, "types", UNKNOWN_TYPE_MESSAGE);
            }
            unique.add(type);
        }
        return TYPES.stream().filter(unique::contains).toList();
    }

    private Set<String> approvedTypeCodes(long memberId) {
        return requestMapper.findApprovedTypes(memberId).stream()
                .map(PartnerTypeRow::getPartnerType).collect(Collectors.toSet());
    }

    /** 가장 최근 신청 (없으면 null) */
    public PartnerRequest findLatest(Long memberId) {
        return requestMapper.findLatestByMemberId(memberId);
    }

    // ===== [A-03] 관리자 승인·반려 =====

    /** status가 비면 전체, 모르는 값이면 400 (BBE-12, 티켓팅 심사 목록과 같게) */
    public PageResponse<PartnerRequestRow> findRequests(String status, PageRequest page) {
        String s = status == null || status.isBlank() ? null : status.trim();
        if (s != null && !STATUSES.contains(s)) {
            throw new AdminActionException(HttpStatus.BAD_REQUEST, INVALID_STATUS_MESSAGE);
        }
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
        // 신청 회원이 ACTIVE인지는 UPDATE 조건으로 본다. 읽은 뒤 정지·탈퇴돼도 승인되지 않는다
        if (requestMapper.updateApproved(requestId, adminId, now) == 0) {
            throw "ACTIVE".equals(request.getMemberStatus()) ? alreadyReviewed() : inactiveApplicant();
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

    /** [A-03] 정지·탈퇴 회원은 관계자로 바꾸지 않는다 (반려는 할 수 있다) */
    private static AdminActionException inactiveApplicant() {
        return new AdminActionException(HttpStatus.CONFLICT, "정지되었거나 탈퇴한 회원의 신청은 승인할 수 없습니다.");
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
