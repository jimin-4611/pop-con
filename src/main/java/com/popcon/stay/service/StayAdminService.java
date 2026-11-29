package com.popcon.stay.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.AdminStayRow;
import com.popcon.stay.mapper.StayMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * [B-01] 관리자 숙소 심사: 승인·반려·숨김. 처리자 권한은 AdminGuard로 DB에서 다시 확인한다.
 * 결과는 숙소 관계자에게 알림으로 보낸다 (커밋 후).
 */
@Service
public class StayAdminService {

    static final Set<String> LISTABLE = Set.of(Stay.PENDING, Stay.APPROVED, Stay.REJECTED, Stay.HIDDEN);
    static final String PARTNER_LINK = "/popspot/?tab=partner";

    private final AdminGuard adminGuard;
    private final StayMapper mapper;
    private final NotificationService notifications;

    public StayAdminService(AdminGuard adminGuard, StayMapper mapper, NotificationService notifications) {
        this.adminGuard = adminGuard;
        this.mapper = mapper;
        this.notifications = notifications;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminStayRow> list(Long adminId, String status, PageRequest page) {
        adminGuard.requireActiveAdmin(adminId);
        String target = status == null ? Stay.PENDING : status.trim().toUpperCase();
        if (!LISTABLE.contains(target)) throw StayRules.bad("볼 수 없는 상태예요.");
        long count = mapper.countAdmin(target);
        if ((long) (page.getPage() - 1) * page.getSize() >= count) return new PageResponse<>(List.of(), count, page);
        return new PageResponse<>(mapper.findAdminPage(target, page), count, page);
    }

    @Transactional
    public void approve(Long adminId, long stayId) {
        adminGuard.requireActiveAdmin(adminId);
        Stay stay = change(stayId, Stay.PENDING, Stay.APPROVED, null);
        notifications.notifyAfterCommit(stay.getOwnerMemberId(), NotificationType.STAY,
                "숙소가 승인됐어요", stay.getName() + " 숙소가 공개됐어요. 날짜별 재고를 열면 예약을 받을 수 있어요.", PARTNER_LINK);
    }

    @Transactional
    public void reject(Long adminId, long stayId, String reason) {
        adminGuard.requireActiveAdmin(adminId);
        String text = AdminGuard.requireReason(reason);
        Stay stay = change(stayId, Stay.PENDING, Stay.REJECTED, text);
        notifications.notifyAfterCommit(stay.getOwnerMemberId(), NotificationType.STAY,
                "숙소 심사가 반려됐어요", stay.getName() + " · 사유: " + text, PARTNER_LINK);
    }

    /**
     * 공개 중인 숙소를 숨긴다. 이미 받은 예약은 그대로 둔다.
     * TODO(확인 필요): 숨긴 숙소의 남은 예약을 자동 취소·환불할지.
     */
    @Transactional
    public void hide(Long adminId, long stayId, String reason) {
        adminGuard.requireActiveAdmin(adminId);
        String text = AdminGuard.requireReason(reason);
        Stay stay = change(stayId, Stay.APPROVED, Stay.HIDDEN, text);
        notifications.notifyAfterCommit(stay.getOwnerMemberId(), NotificationType.STAY,
                "숙소가 숨김 처리됐어요", stay.getName() + " · 사유: " + text, PARTNER_LINK);
    }

    private Stay change(long stayId, String from, String to, String reason) {
        Stay stay = mapper.findById(stayId);
        if (stay == null) throw new StayException(HttpStatus.NOT_FOUND, "숙소를 찾을 수 없어요.");
        if (mapper.changeStatus(stayId, from, to, reason) != 1) {
            throw new StayException(HttpStatus.CONFLICT, "이미 처리됐거나 바꿀 수 없는 상태예요.");
        }
        return stay;
    }
}
