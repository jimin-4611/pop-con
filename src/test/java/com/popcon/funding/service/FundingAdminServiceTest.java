package com.popcon.funding.service;

import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.member.service.AdminActionException;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [F] 관리자 펀딩 심사 단위 테스트 */
class FundingAdminServiceTest {

    private static final long ADMIN = 1L;
    private static final long CREATOR = 2L;
    private static final long FUNDING = 10L;

    private FundingMapper mapper;
    private AdminGuard adminGuard;
    private NotificationService notifications;
    private FundingAdminService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FundingMapper.class);
        adminGuard = mock(AdminGuard.class);
        notifications = mock(NotificationService.class);
        service = new FundingAdminService(mapper, adminGuard, notifications);
        LocalDateTime now = LocalDateTime.now();
        when(mapper.findById(FUNDING)).thenReturn(new FundingRow(FUNDING, "GOODS", CREATOR, null, "생일 응원", 1000, 0, 0,
                now.plusDays(1), now.plusDays(5), "PENDING", 1));
    }

    @Test
    void 승인하면_개설자에게_커밋_후_알린다() {
        when(mapper.approve(eq(FUNDING), any())).thenReturn(1);

        service.approve(ADMIN, FUNDING);

        verify(adminGuard).requireActiveAdmin(ADMIN);
        verify(notifications).notifyAfterCommit(eq(CREATOR), eq("FUNDING"), eq("펀딩이 승인됐어요"), anyString(),
                eq("/popspot/index.html?tab=funding&fundingId=10"));
    }

    @Test
    void 심사_대기가_아니거나_기간이_지났으면_승인하지_않는다() {
        when(mapper.approve(eq(FUNDING), any())).thenReturn(0);

        assertThatThrownBy(() -> service.approve(ADMIN, FUNDING)).isInstanceOf(FundingException.class);
        verify(notifications, never()).notifyAfterCommit(anyLong(), any(), any(), any(), any());
    }

    @Test
    void 반려는_사유가_필요하고_사유를_알림에_담는다() {
        assertThatThrownBy(() -> service.reject(ADMIN, FUNDING, "  ")).isInstanceOf(AdminActionException.class);
        verify(mapper, never()).reject(anyLong(), any());

        when(mapper.reject(FUNDING, "리워드 설명이 부족해요")).thenReturn(1);
        service.reject(ADMIN, FUNDING, " 리워드 설명이 부족해요 ");
        verify(notifications).notifyAfterCommit(eq(CREATOR), eq("FUNDING"), eq("펀딩이 반려됐어요"),
                contains("리워드 설명이 부족해요"), any());
    }

    @Test
    void 관리자가_아니면_아무것도_하지_않는다() {
        doThrow(new AdminActionException(HttpStatus.FORBIDDEN, "관리자 권한이 없습니다.")).when(adminGuard)
                .requireActiveAdmin(ADMIN);

        assertThatThrownBy(() -> service.approve(ADMIN, FUNDING)).isInstanceOf(AdminActionException.class);
        verify(mapper, never()).approve(anyLong(), any());
    }
}
