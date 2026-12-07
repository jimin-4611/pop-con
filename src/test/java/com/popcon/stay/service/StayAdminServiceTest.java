package com.popcon.stay.service;

import com.popcon.common.dto.PageRequest;
import com.popcon.member.service.AdminGuard;
import com.popcon.notification.service.NotificationService;
import com.popcon.stay.domain.Stay;
import com.popcon.stay.dto.StayDtos.AdminStayRow;
import com.popcon.stay.mapper.StayMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [B-01] 승인된 숙소를 고쳐 다시 심사(PENDING)로 돌아온 숙소도 심사 목록에 다시 보이고 승인·반려할 수 있다 */
class StayAdminServiceTest {

    private static final long ADMIN = 1L;
    private static final long OWNER = 22L;
    private static final long STAY = 3L;

    private StayMapper mapper;
    private NotificationService notifications;
    private StayAdminService service;

    @BeforeEach
    void setUp() {
        mapper = mock(StayMapper.class);
        notifications = mock(NotificationService.class);
        service = new StayAdminService(mock(AdminGuard.class), mapper, notifications);
        Stay stay = new Stay();
        stay.setStayId(STAY);
        stay.setOwnerMemberId(OWNER);
        stay.setName("팝콘 스테이 2호점");
        stay.setStatus(Stay.PENDING);
        when(mapper.findById(STAY)).thenReturn(stay);
    }

    @Test
    void 다시_심사_중인_숙소가_심사_목록에_보인다() {
        PageRequest page = new PageRequest(1, 12);
        AdminStayRow row = new AdminStayRow(STAY, "팝콘 스테이 2호점", "HOTEL", "서울", "주인", Stay.PENDING, null, 1,
                LocalDateTime.now(), LocalDateTime.now());
        when(mapper.countAdmin(Stay.PENDING)).thenReturn(1L);
        when(mapper.findAdminPage(Stay.PENDING, page)).thenReturn(List.of(row));

        assertThat(service.list(ADMIN, null, page).getContent()).containsExactly(row);
    }

    @Test
    void 다시_심사_중인_숙소를_승인하면_APPROVED로_공개된다() {
        when(mapper.changeStatus(STAY, Stay.PENDING, Stay.APPROVED, null)).thenReturn(1);

        service.approve(ADMIN, STAY);

        verify(mapper).changeStatus(STAY, Stay.PENDING, Stay.APPROVED, null);
        verify(notifications).notifyAfterCommit(eq(OWNER), anyString(), eq("숙소가 승인됐어요"), anyString(), anyString());
    }

    @Test
    void 다시_심사_중인_숙소를_반려하면_사유와_함께_REJECTED가_된다() {
        when(mapper.changeStatus(STAY, Stay.PENDING, Stay.REJECTED, "사진이 실제와 달라요")).thenReturn(1);

        service.reject(ADMIN, STAY, " 사진이 실제와 달라요 ");

        verify(mapper).changeStatus(STAY, Stay.PENDING, Stay.REJECTED, "사진이 실제와 달라요");
        verify(notifications).notifyAfterCommit(eq(OWNER), anyString(), eq("숙소 심사가 반려됐어요"), anyString(), anyString());
    }
}
