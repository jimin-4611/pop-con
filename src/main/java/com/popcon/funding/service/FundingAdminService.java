package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.funding.domain.FundingCodes;
import com.popcon.funding.dto.FundingDtos.AdminFundingRow;
import com.popcon.funding.dto.FundingDtos.FundingEditView;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.EditRow;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * [F] 관리자 펀딩 심사 (출처 INTERNAL 행사처럼 승인 필요). 처리자 권한은 AdminGuard로 DB에서 다시 확인한다.
 * TODO(확인 필요): 심사 처리 이력(누가 언제)을 남길 테이블이 없다. 관리자 처리 이력(A)에 합칠지 정할 것.
 */
@Service
public class FundingAdminService {
    static final Set<String> REVIEW_STATUSES = Set.of(FundingCodes.PENDING, FundingCodes.OPEN, FundingCodes.REJECTED,
            FundingCodes.SUCCEEDED, FundingCodes.FAILED, FundingCodes.CANCELLED);

    private final FundingMapper mapper;
    private final AdminGuard adminGuard;
    private final NotificationService notifications;

    public FundingAdminService(FundingMapper mapper, AdminGuard adminGuard, NotificationService notifications) {
        this.mapper = mapper;
        this.adminGuard = adminGuard;
        this.notifications = notifications;
    }

    public PageResponse<AdminFundingRow> list(long adminId, String status, PageRequest page) {
        adminGuard.requireActiveAdmin(adminId);
        String safe = status != null && REVIEW_STATUSES.contains(status) ? status : FundingCodes.PENDING;
        return new PageResponse<>(mapper.findForReview(safe, page), mapper.countForReview(safe), page);
    }

    public FundingEditView detail(long adminId, long fundingId) {
        adminGuard.requireActiveAdmin(adminId);
        EditRow row = mapper.findEditRow(fundingId, LocalDateTime.now(Policy.ZONE));
        if (row == null) throw FundingException.notFound();
        return FundingPartnerService.toEditView(mapper, row);
    }

    @Transactional
    public void approve(long adminId, long fundingId) {
        adminGuard.requireActiveAdmin(adminId);
        FundingRow row = requireExisting(fundingId);
        if (mapper.approve(fundingId, LocalDateTime.now(Policy.ZONE)) == 0) {
            throw FundingException.conflict(FundingCodes.PENDING.equals(row.status())
                    ? "모집 종료 시각이 지난 펀딩은 승인할 수 없어요. 반려해 주세요."
                    : "심사 대기 중인 펀딩만 승인할 수 있어요.");
        }
        notifications.notifyAfterCommit(row.creatorMemberId(), NotificationType.FUNDING, "펀딩이 승인됐어요",
                "'" + row.title() + "' 펀딩이 공개됐어요. 모집 시작 시각부터 후원을 받아요.",
                FundingLinks.detail(fundingId));
    }

    @Transactional
    public void reject(long adminId, long fundingId, String reason) {
        adminGuard.requireActiveAdmin(adminId);
        String trimmed = AdminGuard.requireReason(reason);
        FundingRow row = requireExisting(fundingId);
        if (mapper.reject(fundingId, trimmed) == 0) throw FundingException.conflict("심사 대기 중인 펀딩만 반려할 수 있어요.");
        notifications.notifyAfterCommit(row.creatorMemberId(), NotificationType.FUNDING, "펀딩이 반려됐어요",
                "'" + row.title() + "' 사유: " + trimmed, FundingLinks.partner());
    }

    private FundingRow requireExisting(long fundingId) {
        FundingRow row = mapper.findById(fundingId);
        if (row == null) throw FundingException.notFound();
        return row;
    }
}
