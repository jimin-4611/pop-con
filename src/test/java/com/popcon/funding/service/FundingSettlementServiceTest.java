package com.popcon.funding.service;

import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPledgeMapper.Backer;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** [F] 마감 정산과 환불 단위 테스트 */
class FundingSettlementServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 20, 0, 1);
    private static final long FUNDING = 10L;
    private static final long CREATOR = 2L;

    private FundingMapper mapper;
    private FundingPledgeMapper pledgeMapper;
    private NotificationService notifications;
    private OrderPaymentLedger payments;
    private FundingSettlementService service;

    @BeforeEach
    void setUp() {
        mapper = mock(FundingMapper.class);
        pledgeMapper = mock(FundingPledgeMapper.class);
        notifications = mock(NotificationService.class);
        payments = mock(OrderPaymentLedger.class);
        // 환불기는 실제 객체로 (매퍼만 가짜)
        service = new FundingSettlementService(mapper, pledgeMapper,
                new FundingRefunder(pledgeMapper, notifications, payments), notifications);
    }

    private static FundingRow closed(String type, String status, long pledged) {
        return new FundingRow(FUNDING, type, CREATOR, null, "생일 응원", 100_000, pledged, 3,
                NOW.minusDays(10), NOW.minusMinutes(1), status, 4);
    }

    @Test
    void 이미_정산됐거나_마감_전이면_아무것도_하지_않는다() {
        when(mapper.closeFunding(FUNDING, NOW)).thenReturn(0);

        assertThat(service.settle(FUNDING, NOW)).isNull();
        verify(mapper, never()).findById(anyLong());
        verifyNoInteractions(pledgeMapper, notifications);
    }

    @Test
    void 목표에_못_미치면_결제한_후원을_모두_환불하고_회원별로_한_번씩_알린다() {
        when(mapper.closeFunding(FUNDING, NOW)).thenReturn(1);
        when(mapper.findById(FUNDING)).thenReturn(closed("GOODS", "FAILED", 40_000));
        when(pledgeMapper.lockPledgedByFunding(FUNDING)).thenReturn(List.of(
                new Backer(1L, 7L, null, 10_000, 31L, 1), new Backer(2L, 8L, null, 20_000, 30L, 2),
                new Backer(3L, 7L, null, 10_000, 31L, 1)));
        when(pledgeMapper.refundPledges(List.of(1L, 2L, 3L), NOW)).thenReturn(3);

        assertThat(service.settle(FUNDING, NOW)).isEqualTo("FAILED");

        verify(mapper).cancelOpenBuses(FUNDING);
        verify(pledgeMapper).refundPledges(List.of(1L, 2L, 3L), NOW);
        // 결제 서버로 결제한 후원은 PG 환불 요청을 같은 트랜잭션에 남긴다
        verify(payments).requestRefund(OrderPaymentType.FUNDING, List.of(1L, 2L, 3L), RefundReason.FUNDING_FAIL);
        // 환불한 후원의 리워드 수량을 리워드마다 합쳐서 돌려준다 (ID 오름차순). 버스가 없으면 좌석은 건드리지 않는다
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(pledgeMapper);
        order.verify(pledgeMapper).releaseRewardQty(30L, 2);
        order.verify(pledgeMapper).releaseRewardQty(31L, 2);
        verify(pledgeMapper, never()).releaseBusSeats(anyLong(), org.mockito.ArgumentMatchers.anyInt());
        verify(notifications).notifyAfterCommit(eq(7L), eq(NotificationType.FUNDING), anyString(),
                contains("20,000원"), any());
        verify(notifications).notifyAfterCommit(eq(8L), eq(NotificationType.FUNDING), anyString(),
                contains("20,000원"), any());
        verify(notifications).notifyAfterCommit(eq(CREATOR), eq(NotificationType.FUNDING), anyString(), anyString(), any());
        verify(notifications, times(3)).notifyAfterCommit(anyLong(), any(), any(), any(), any());
    }

    @Test
    void 성공한_팬_버스는_버스를_확정하고_최소_인원_미달_버스_후원만_환불한다() {
        when(mapper.closeFunding(FUNDING, NOW)).thenReturn(1);
        when(mapper.findById(FUNDING)).thenReturn(closed("BUS", "SUCCEEDED", 150_000));
        when(mapper.findCancelledBusIds(FUNDING)).thenReturn(List.of(51L));
        when(pledgeMapper.lockPledgedByBuses(List.of(51L))).thenReturn(List.of(new Backer(4L, 9L, 51L, 35_000, 30L, 1)));
        when(pledgeMapper.findPledgedMemberIds(FUNDING)).thenReturn(List.of(7L, 8L));

        assertThat(service.settle(FUNDING, NOW)).isEqualTo("SUCCEEDED");

        verify(mapper).settleBuses(FUNDING);
        verify(pledgeMapper).refundPledges(List.of(4L), NOW);
        verify(payments).requestRefund(OrderPaymentType.FUNDING, List.of(4L), RefundReason.FUNDING_FAIL);
        // 운행이 취소된 버스의 환불 후원도 리워드 수량·버스 좌석을 돌려준다
        verify(pledgeMapper).releaseRewardQty(30L, 1);
        verify(pledgeMapper).releaseBusSeats(51L, 1);
        verify(pledgeMapper, never()).lockPledgedByFunding(anyLong());
        verify(notifications).notifyAfterCommit(eq(9L), any(), eq("버스 운행이 취소됐어요"), contains("35,000원"), any());
        // 후원자 전체에게 가는 성공 알림은 한 묶음으로 저장한다
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<NotificationService.Notice>> notices =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(notifications).notifyAllAfterCommit(notices.capture());
        assertThat(notices.getValue()).extracting(NotificationService.Notice::memberId).containsExactly(7L, 8L);
        assertThat(notices.getValue()).allMatch(n -> n.title().equals("후원한 펀딩이 목표를 달성했어요")
                && n.linkUrl().equals("/popspot/index.html?tab=funding&fundingId=10"));
        verify(notifications).notifyAfterCommit(eq(CREATOR), any(), eq("펀딩이 성공했어요"), anyString(), any());
    }

    @Test
    void 성공한_일반_펀딩은_버스를_건드리지_않고_환불하지_않는다() {
        when(mapper.closeFunding(FUNDING, NOW)).thenReturn(1);
        when(mapper.findById(FUNDING)).thenReturn(closed("GOODS", "SUCCEEDED", 150_000));
        when(pledgeMapper.findPledgedMemberIds(FUNDING)).thenReturn(List.of());

        assertThat(service.settle(FUNDING, NOW)).isEqualTo("SUCCEEDED");

        verify(mapper, never()).settleBuses(anyLong());
        verify(pledgeMapper, never()).refundPledges(anyList(), any());
    }
}
