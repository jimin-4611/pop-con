package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.funding.dto.FundingDtos.FundingForm;
import com.popcon.funding.dto.FundingDtos.RewardForm;
import com.popcon.funding.dto.FundingDtos.SavedFunding;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingMapper.NewFunding;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPostMapper;
import com.popcon.notification.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [F] 관계자 펀딩 관리 (소유자 검증·낙관적 락·취소 환불) 단위 테스트 */
class FundingPartnerServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);
    private static final long OWNER = 2L;
    private static final long OTHER = 3L;
    private static final long FUNDING = 10L;

    private FundingMapper mapper;
    private FundingPledgeMapper pledgeMapper;
    private FundingPostMapper postMapper;
    private FundingMemberGuard guard;
    private FundingRefunder refunder;
    private NotificationService notifications;
    private FundingPartnerService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FundingMapper.class);
        pledgeMapper = mock(FundingPledgeMapper.class);
        postMapper = mock(FundingPostMapper.class);
        guard = mock(FundingMemberGuard.class);
        refunder = mock(FundingRefunder.class);
        notifications = mock(NotificationService.class);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.ofHours(9)), Policy.ZONE);
        service = new FundingPartnerService(mapper, pledgeMapper, postMapper, guard, refunder, notifications, clock);
        when(mapper.countActiveType(anyString())).thenReturn(1);
    }

    private static FundingForm form(Integer version) {
        return new FundingForm("GOODS", null, "생일 응원", null, null, null, 500_000, NOW.plusDays(1), NOW.plusDays(10),
                List.of(new RewardForm("굿즈", null, 15000, 100, 2)), null, null, version);
    }

    private static FundingRow row(long creator, String status, LocalDateTime endsAt) {
        return new FundingRow(FUNDING, "GOODS", creator, null, "생일 응원", 500_000, 30_000, 2,
                NOW.minusDays(1), endsAt, status, 5);
    }

    @Test
    void 등록은_행사_주최_관계자만_하고_리워드와_함께_DRAFT로_만든다() {
        doAnswer(invocation -> {
            invocation.<NewFunding>getArgument(0).fundingId = FUNDING;
            return 1;
        }).when(mapper).insertFunding(any());

        SavedFunding saved = service.create(OWNER, form(null));

        assertThat(saved).isEqualTo(new SavedFunding(FUNDING, 0, "DRAFT"));
        verify(guard).requireOrganizer(OWNER);
        verify(mapper).insertRewards(eq(FUNDING), any());
        verify(mapper, never()).insertBuses(anyLong(), any());
    }

    @Test
    void 관계자가_아니면_등록하지_않는다() {
        doThrow(FundingException.forbidden("승인된 행사 주최 관계자만")).when(guard).requireOrganizer(OTHER);

        assertThatThrownBy(() -> service.create(OTHER, form(null))).hasMessageContaining("행사 주최");
        verify(mapper, never()).insertFunding(any());
    }

    @Test
    void 모르는_유형이면_버스_안내보다_유형_안내를_먼저_한다() {
        when(mapper.countActiveType("ZZZ")).thenReturn(0);
        FundingForm unknown = new FundingForm("ZZZ", null, "생일 응원", null, null, null, 500_000, NOW.plusDays(1),
                NOW.plusDays(10), List.of(new RewardForm("굿즈", null, 15000, 100, 2)),
                List.of(new com.popcon.funding.dto.FundingDtos.BusForm("서울", "잠실", NOW.plusDays(11), null, 40, 10)),
                null, null);

        assertThatThrownBy(() -> service.create(OWNER, unknown))
                .isInstanceOfSatisfying(FundingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("펀딩 유형").doesNotContain("팬 버스");
                });
        verify(mapper, never()).insertFunding(any());
    }

    @Test
    void 공개되지_않은_행사에는_연결할_수_없다() {
        FundingForm linked = new FundingForm("GOODS", 77L, "생일 응원", null, null, null, 500_000, NOW.plusDays(1),
                NOW.plusDays(10), List.of(new RewardForm("굿즈", null, 15000, 100, 2)), null, null, null);
        when(mapper.findVisibleEventTitle(77L)).thenReturn(null);

        assertThatThrownBy(() -> service.create(OWNER, linked)).hasMessageContaining("연결할 행사");
        verify(mapper, never()).insertFunding(any());
    }

    @Test
    void 버전이_다르면_다른_곳에서_먼저_고쳤다고_알리고_리워드를_건드리지_않는다() {
        when(mapper.updateFunding(eq(FUNDING), eq(OWNER), eq(4), any(), any(), any(), any(), any(), any(), anyInt(),
                any(), any())).thenReturn(0);
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "DRAFT", NOW.plusDays(10)));

        assertThatThrownBy(() -> service.update(OWNER, FUNDING, form(4)))
                .isInstanceOfSatisfying(FundingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("다른 곳에서 먼저 수정했어요");
                });
        verify(mapper, never()).deleteRewards(anyLong());
    }

    @Test
    void 남의_펀딩은_없는_펀딩처럼_404() {
        when(mapper.updateFunding(eq(FUNDING), eq(OTHER), eq(5), any(), any(), any(), any(), any(), any(), anyInt(),
                any(), any())).thenReturn(0);
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "DRAFT", NOW.plusDays(10)));

        assertThatThrownBy(() -> service.update(OTHER, FUNDING, form(5)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.backers(OTHER, FUNDING, new com.popcon.common.dto.PageRequest()))
                .isInstanceOf(FundingException.class);
    }

    @Test
    void 수정에_성공하면_리워드를_통째로_바꾼다() {
        when(mapper.updateFunding(eq(FUNDING), eq(OWNER), eq(5), any(), any(), any(), any(), any(), any(), anyInt(),
                any(), any())).thenReturn(1);
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "DRAFT", NOW.plusDays(10)));

        service.update(OWNER, FUNDING, form(5));

        verify(mapper).deleteRewards(FUNDING);
        verify(mapper).deleteBuses(FUNDING);
        verify(mapper).insertRewards(eq(FUNDING), any());
    }

    @Test
    void 모집_중_취소는_결제한_후원을_환불한다() {
        FundingRow open = row(OWNER, "OPEN", NOW.plusDays(3));
        when(mapper.lockById(FUNDING)).thenReturn(open);
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "CANCELLED", NOW.plusDays(3)));

        assertThat(service.cancel(OWNER, FUNDING).status()).isEqualTo("CANCELLED");

        verify(mapper).markCancelled(FUNDING);
        verify(mapper).cancelOpenBuses(FUNDING);
        verify(refunder).refundAll(eq(open), eq(NOW), anyString(), anyString());
    }

    @Test
    void 심사_전_취소는_환불할_것이_없다() {
        when(mapper.lockById(FUNDING)).thenReturn(row(OWNER, "DRAFT", NOW.plusDays(3)));
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "CANCELLED", NOW.plusDays(3)));

        service.cancel(OWNER, FUNDING);

        verify(refunder, never()).refundAll(any(), any(), any(), any());
    }

    @Test
    void 마감된_펀딩은_정산에_맡기고_취소하지_않는다() {
        when(mapper.lockById(FUNDING)).thenReturn(row(OWNER, "OPEN", NOW.minusMinutes(1)));

        assertThatThrownBy(() -> service.cancel(OWNER, FUNDING)).hasMessageContaining("정산 중");
        verify(mapper, never()).markCancelled(anyLong());
    }

    @Test
    void 심사_요청은_리워드가_있어야_한다() {
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "DRAFT", NOW.plusDays(3)));
        when(mapper.countRewards(FUNDING)).thenReturn(0);

        assertThatThrownBy(() -> service.submit(OWNER, FUNDING, 5)).hasMessageContaining("리워드를 하나 이상");
        verify(mapper, never()).submit(anyLong(), anyLong(), anyInt(), any());
    }

    @Test
    void 취소된_펀딩에는_소식을_올릴_수_없다() {
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "CANCELLED", NOW.plusDays(3)));

        assertThatThrownBy(() -> service.postNotice(OWNER, FUNDING, "소식"))
                .isInstanceOfSatisfying(FundingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(postMapper, never()).insert(anyLong(), anyLong(), anyString(), anyString());
    }

    @Test
    void 소식을_올리면_결제한_후원자에게_알린다() {
        when(mapper.findById(FUNDING)).thenReturn(row(OWNER, "OPEN", NOW.plusDays(3)));
        when(pledgeMapper.findPledgedMemberIds(FUNDING)).thenReturn(List.of(7L, 8L));

        service.postNotice(OWNER, FUNDING, "  버스 출발 장소가 바뀌었어요  ");

        verify(postMapper).insert(FUNDING, OWNER, "NOTICE", "버스 출발 장소가 바뀌었어요");
        // 후원자 전체에게 가는 알림은 한 묶음으로 저장한다
        verify(notifications).notifyAllAfterCommit(List.of(
                new NotificationService.Notice(7L, "FUNDING", "'" + row(OWNER, "OPEN", NOW.plusDays(3)).title() + "' 새 소식",
                        "버스 출발 장소가 바뀌었어요", "/popspot/index.html?tab=funding&fundingId=10"),
                new NotificationService.Notice(8L, "FUNDING", "'" + row(OWNER, "OPEN", NOW.plusDays(3)).title() + "' 새 소식",
                        "버스 출발 장소가 바뀌었어요", "/popspot/index.html?tab=funding&fundingId=10")));
    }
}
