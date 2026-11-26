package com.popcon.member.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.event.dto.EventSearchCondition;
import com.popcon.event.service.EventService;
import com.popcon.member.dto.AdminActivityRow;
import com.popcon.member.dto.AdminMemberSummary;
import com.popcon.member.mapper.AdminDashboardMapper;
import com.popcon.member.mapper.PartnerRequestMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 관리자 대시보드: 지금 상태를 한눈에 보는 집계와 처리 이력. 읽기만 한다.
 * TODO(확인 필요): 기능설계서의 관리자 대시보드·감사 로그 기능 ID와 표시 항목을 확인한다.
 */
@Service
public class AdminDashboardService {

    /** "최근 가입"으로 세는 기간 (일). 화면 표시용 */
    static final int RECENT_JOIN_DAYS = 7;

    private final AdminDashboardMapper dashboardMapper;
    private final PartnerRequestMapper requestMapper;
    private final EventService eventService;

    public AdminDashboardService(AdminDashboardMapper dashboardMapper, PartnerRequestMapper requestMapper,
                                 EventService eventService) {
        this.dashboardMapper = dashboardMapper;
        this.requestMapper = requestMapper;
        this.eventService = eventService;
    }

    public record Summary(AdminMemberSummary members, int recentJoinDays, long pendingPartnerRequests,
                          long ongoingEvents) {
    }

    public Summary summary() {
        LocalDateTime recentSince = LocalDateTime.now(Policy.ZONE).minusDays(RECENT_JOIN_DAYS);
        EventSearchCondition ongoing = new EventSearchCondition();
        ongoing.setSize(1);
        return new Summary(dashboardMapper.findMemberSummary(recentSince), RECENT_JOIN_DAYS,
                requestMapper.countPage("PENDING"), eventService.search(ongoing).getTotalCount());
    }

    public PageResponse<AdminActivityRow> activity(PageRequest page) {
        return new PageResponse<>(dashboardMapper.findActivity(page), dashboardMapper.countActivity(), page);
    }
}
