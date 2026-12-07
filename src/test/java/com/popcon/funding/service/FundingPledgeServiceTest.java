package com.popcon.funding.service;

import com.popcon.common.constant.Policy;
import com.popcon.funding.dto.FundingDtos.PledgeRequest;
import com.popcon.funding.mapper.FundingMapper;
import com.popcon.funding.mapper.FundingMapper.FundingRow;
import com.popcon.funding.mapper.FundingPledgeMapper;
import com.popcon.funding.mapper.FundingPledgeMapper.BusRow;
import com.popcon.funding.mapper.FundingPledgeMapper.NewPledge;
import com.popcon.funding.mapper.FundingPledgeMapper.PledgeRow;
import com.popcon.funding.mapper.FundingPledgeMapper.RewardRow;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.orderpayment.domain.OrderPaymentType;
import com.popcon.orderpayment.service.OrderPaymentLedger;
import com.popcon.orderpayment.service.OrderPaymentLedger.RefundReason;
import com.popcon.ticketing.repository.BookingGuardRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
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
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [F] 후원 선점·결제 결과 반영·결제 건너뛰기·취소(환불)·만료 단위 테스트 */
class FundingPledgeServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 12, 0);
    private static final long MEMBER = 7L;
    private static final long CREATOR = 2L;
    private static final long FUNDING = 10L;
    private static final long REWARD = 100L;
    private static final long BUS = 500L;
    private static final long PLEDGE = 900L;

    private FundingMapper fundingMapper;
    private FundingPledgeMapper pledgeMapper;
    private FundingMemberGuard guard;
    private NotificationService notifications;
    private OrderPaymentLedger payments;
    private BookingGuardRepository bookingGuard;
    private FundingPledgeService service;

    @BeforeEach
    void setUp() {
        fundingMapper = mock(FundingMapper.class);
        pledgeMapper = mock(FundingPledgeMapper.class);
        guard = mock(FundingMemberGuard.class);
        notifications = mock(NotificationService.class);
        payments = mock(OrderPaymentLedger.class);
        bookingGuard = mock(BookingGuardRepository.class);
        when(bookingGuard.tryAcquireHoldRate(anyLong(), anyLong())).thenReturn(true);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.ofHours(9)), Policy.ZONE);
        service = new FundingPledgeService(fundingMapper, pledgeMapper, guard, notifications, payments, bookingGuard,
                clock);
        // insert가 AUTO_INCREMENT 키를 채워 주는 것처럼
        doAnswer(invocation -> {
            invocation.<NewPledge>getArgument(0).pledgeId = PLEDGE;
            return 1;
        }).when(pledgeMapper).insertPledge(any());
    }

    private static FundingRow funding(String type, String status, LocalDateTime startsAt, LocalDateTime endsAt) {
        return new FundingRow(FUNDING, type, CREATOR, null, "생일 응원", 1_000_000, 0, 0, startsAt, endsAt, status, 3);
    }

    private static FundingRow open(String type) {
        return funding(type, "OPEN", NOW.minusDays(1), NOW.plusDays(5));
    }

    private void givenReward(int price, int maxPerMember) {
        when(pledgeMapper.findReward(REWARD, FUNDING))
                .thenReturn(new RewardRow(REWARD, FUNDING, "굿즈 세트", price, 100, 0, maxPerMember));
    }

    private static PledgeRow pledge(String status, Long busId, LocalDateTime holdExpiresAt) {
        return new PledgeRow(PLEDGE, FUNDING, REWARD, MEMBER, busId, 2, 30000, status, holdExpiresAt);
    }

    // ---------- 선점 ----------

    @Test
    void 선점은_리워드를_조건부로_잡고_서버가_계산한_금액과_만료시각으로_저장한다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 4);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 2)).thenReturn(1);
        when(pledgeMapper.sumActiveQty(MEMBER, REWARD)).thenReturn(0);

        service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 2));

        ArgumentCaptor<NewPledge> saved = ArgumentCaptor.forClass(NewPledge.class);
        verify(pledgeMapper).insertPledge(saved.capture());
        assertThat(saved.getValue().amount).isEqualTo(30000);
        assertThat(saved.getValue().qty).isEqualTo(2);
        assertThat(saved.getValue().holdExpiresAt).isEqualTo(NOW.plusMinutes(Policy.FUNDING_PLEDGE_HOLD_MINUTES));
        verify(guard).requireVerified(MEMBER);
        verify(pledgeMapper).findView(PLEDGE, MEMBER, NOW);
    }

    @Test
    void 선점은_회원_행을_잠근_뒤_펀딩_행을_공유_잠금하고_리워드_버스_순서로_잡는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("BUS"));
        givenReward(35000, 4);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 1)).thenReturn(1);
        when(pledgeMapper.findBus(BUS, FUNDING)).thenReturn(new BusRow(BUS, FUNDING, "부산 1호차", "OPEN"));
        when(pledgeMapper.reserveBusSeats(BUS, FUNDING, 1)).thenReturn(1);

        service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, BUS, 1));

        InOrder order = inOrder(bookingGuard, pledgeMapper, guard, fundingMapper);
        order.verify(bookingGuard).tryAcquireHoldRate(eq(MEMBER), anyLong());
        order.verify(pledgeMapper).lockMember(MEMBER);
        order.verify(guard).requireVerified(MEMBER);
        order.verify(fundingMapper).lockByIdForShare(FUNDING);
        order.verify(pledgeMapper).countPendingPledges(MEMBER, FUNDING, NOW);
        order.verify(pledgeMapper).reserveRewardQty(REWARD, FUNDING, 1);
        order.verify(pledgeMapper).reserveBusSeats(BUS, FUNDING, 1);
        order.verify(pledgeMapper).insertPledge(any());
        verify(fundingMapper, never()).findById(anyLong());
    }

    @Test
    void 선점_요청이_너무_잦으면_429이고_아무것도_잠그지_않는다() {
        when(bookingGuard.tryAcquireHoldRate(eq(MEMBER), anyLong())).thenReturn(false);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        verify(pledgeMapper, never()).lockMember(anyLong());
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 이_펀딩에_결제_대기_후원이_한도만큼_있으면_409이고_수량을_잡지_않는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 4);
        when(pledgeMapper.countPendingPledges(MEMBER, FUNDING, NOW)).thenReturn(Policy.FUNDING_MAX_PENDING_PER_MEMBER);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .isInstanceOfSatisfying(FundingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("결제를 기다리는 후원이 " + Policy.FUNDING_MAX_PENDING_PER_MEMBER + "건");
                });
        InOrder order = inOrder(pledgeMapper);
        order.verify(pledgeMapper).lockMember(MEMBER);
        order.verify(pledgeMapper).countPendingPledges(MEMBER, FUNDING, NOW);
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 결제_대기_후원이_한도보다_적으면_선점한다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 4);
        when(pledgeMapper.countPendingPledges(MEMBER, FUNDING, NOW)).thenReturn(Policy.FUNDING_MAX_PENDING_PER_MEMBER - 1);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 1)).thenReturn(1);

        service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1));

        verify(pledgeMapper).insertPledge(any());
    }

    @Test
    void 남은_수량이_없으면_409이고_후원을_만들지_않는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 4);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 1)).thenReturn(0);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 이미_잡은_수량과_합쳐_1인_한도를_넘으면_막는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 4);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 2)).thenReturn(1);
        when(pledgeMapper.sumActiveQty(MEMBER, REWARD)).thenReturn(3);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 2)))
                .hasMessageContaining("한 사람당 4개까지");
        // 수량 차감은 같은 트랜잭션이라 예외로 롤백된다
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 한_번에_1인_한도보다_많이_고르면_수량을_잡지_않는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 2);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 3)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
    }

    @Test
    void 수량을_비우거나_1개보다_적게_고르면_수량_안내로_400이고_아무것도_잡지_않는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));
        givenReward(15000, 2);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, null)))
                .isInstanceOfSatisfying(FundingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("후원 수량");
                });
        for (int qty : new int[] {0, -1}) {
            assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, qty)))
                    .isInstanceOfSatisfying(FundingException.class, e -> {
                        assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                        assertThat(e.getMessage()).contains("1개 이상").doesNotContain("한 사람당");
                    });
        }
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 개설자는_자기_펀딩에_후원할_수_없다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("GOODS"));

        assertThatThrownBy(() -> service.pledge(CREATOR, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
    }

    @Test
    void 모집_전이나_마감_뒤에는_선점할_수_없다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(funding("GOODS", "OPEN", NOW.plusHours(1), NOW.plusDays(3)));
        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .hasMessageContaining("아직 모집이 시작되지 않았어요");

        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(funding("GOODS", "OPEN", NOW.minusDays(3), NOW));
        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .hasMessageContaining("모집이 끝난");

        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(funding("GOODS", "PENDING", NOW.minusDays(1), NOW.plusDays(3)));
        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .isInstanceOfSatisfying(FundingException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(pledgeMapper, never()).reserveRewardQty(anyLong(), anyLong(), anyInt());
    }

    @Test
    void 팬_버스는_리워드_다음에_버스_좌석을_잡고_좌석이_없으면_409() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("BUS"));
        givenReward(35000, 4);
        when(pledgeMapper.reserveRewardQty(REWARD, FUNDING, 1)).thenReturn(1);
        when(pledgeMapper.findBus(BUS, FUNDING)).thenReturn(new BusRow(BUS, FUNDING, "부산 1호차", "OPEN"));
        when(pledgeMapper.reserveBusSeats(BUS, FUNDING, 1)).thenReturn(0);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, BUS, 1)))
                .hasMessageContaining("버스 좌석이 부족해요");
        InOrder order = inOrder(pledgeMapper);
        order.verify(pledgeMapper).reserveRewardQty(REWARD, FUNDING, 1);
        order.verify(pledgeMapper).reserveBusSeats(BUS, FUNDING, 1);
        verify(pledgeMapper, never()).insertPledge(any());
    }

    @Test
    void 팬_버스에서_버스를_안_고르면_막는다() {
        when(fundingMapper.lockByIdForShare(FUNDING)).thenReturn(open("BUS"));
        givenReward(35000, 4);

        assertThatThrownBy(() -> service.pledge(MEMBER, FUNDING, new PledgeRequest(REWARD, null, 1)))
                .hasMessageContaining("탑승할 버스");
    }

    // ---------- 결제 결과 반영 (결제 서버 메시지) ----------

    private void givenLocked(PledgeRow row) {
        when(pledgeMapper.findPledgeById(PLEDGE)).thenReturn(row);
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(row);
    }

    @Test
    void 결제_승인은_펀딩_후원_순서로_잠그고_후원_금액을_한_번_더한_뒤_확정하고_커밋_후_알린다() {
        givenLocked(pledge("PENDING", null, NOW.minusMinutes(1)));
        when(fundingMapper.addPledged(FUNDING, 30000, NOW)).thenReturn(1);
        when(pledgeMapper.markPledged(PLEDGE, NOW)).thenReturn(1);

        service.applyPaymentResult(PLEDGE, true);

        InOrder order = inOrder(fundingMapper, pledgeMapper);
        order.verify(fundingMapper).lockById(FUNDING);
        order.verify(pledgeMapper).lockPledge(PLEDGE);
        order.verify(fundingMapper).addPledged(FUNDING, 30000, NOW);
        order.verify(pledgeMapper).markPledged(PLEDGE, NOW);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.FUNDING), anyString(),
                anyString(), eq("/popspot/index.html?tab=my-fundings"));
        verify(payments, never()).requestRefund(any(), any(), any());
    }

    @Test
    void 같은_승인_메시지가_다시_와도_금액을_두_번_더하지_않는다() {
        givenLocked(pledge("PLEDGED", null, null));

        service.applyPaymentResult(PLEDGE, true);

        verify(fundingMapper, never()).addPledged(anyLong(), anyInt(), any());
        verify(pledgeMapper, never()).markPledged(anyLong(), any());
        verify(notifications, never()).notifyAfterCommit(anyLong(), any(), any(), any(), any());
    }

    @Test
    void 결제_거절은_후원을_닫고_리워드와_버스_좌석을_돌려준다() {
        givenLocked(pledge("PENDING", BUS, NOW.plusMinutes(3)));
        when(pledgeMapper.cancelPledge(PLEDGE, MEMBER, "PENDING", NOW)).thenReturn(1);

        service.applyPaymentResult(PLEDGE, false);

        verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        verify(pledgeMapper).releaseBusSeats(BUS, 2);
        verify(fundingMapper, never()).addPledged(anyLong(), anyInt(), any());

        // 같은 거절 메시지가 다시 오면 이미 닫힌 후원이라 수량을 또 돌려주지 않는다
        givenLocked(pledge("CANCELLED", BUS, null));
        service.applyPaymentResult(PLEDGE, false);
        verify(pledgeMapper).releaseRewardQty(REWARD, 2);
    }

    @Test
    void 승인됐는데_그새_모집이_끝났으면_후원을_닫고_수량을_돌려주며_환불을_남긴다() {
        givenLocked(pledge("PENDING", null, NOW.plusMinutes(3)));
        when(fundingMapper.addPledged(FUNDING, 30000, NOW)).thenReturn(0);
        when(pledgeMapper.cancelPledge(PLEDGE, MEMBER, "PENDING", NOW)).thenReturn(1);
        when(payments.requestRefund(OrderPaymentType.FUNDING, List.of(PLEDGE), RefundReason.ORDER_VOID)).thenReturn(1);

        service.applyPaymentResult(PLEDGE, true);

        verify(pledgeMapper, never()).markPledged(anyLong(), any());
        verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        verify(payments).requestRefund(OrderPaymentType.FUNDING, List.of(PLEDGE), RefundReason.ORDER_VOID);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.FUNDING), anyString(), anyString(), any());
    }

    // ---------- 결제 서버가 없는 환경의 결제 건너뛰기 ----------

    @Test
    void 결제_건너뛰기는_펀딩을_먼저_잠그고_모인_금액을_더한_뒤_후원을_확정하고_커밋_후_알린다() {
        PledgeRow pending = pledge("PENDING", null, NOW.plusMinutes(5));
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pending);
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(fundingMapper.addPledged(FUNDING, 30000, NOW)).thenReturn(1);
        when(pledgeMapper.confirmPledge(PLEDGE, MEMBER, NOW)).thenReturn(1);

        service.confirmWithoutPayment(MEMBER, PLEDGE);

        InOrder order = inOrder(fundingMapper, pledgeMapper);
        order.verify(fundingMapper).lockById(FUNDING);
        order.verify(fundingMapper).addPledged(FUNDING, 30000, NOW);
        order.verify(pledgeMapper).confirmPledge(PLEDGE, MEMBER, NOW);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.FUNDING), anyString(),
                anyString(), eq("/popspot/index.html?tab=my-fundings"));
    }

    @Test
    void 이미_확정된_후원을_다시_건너뛰기해도_금액을_두_번_더하지_않는다() {
        when(pledgeMapper.findPledge(PLEDGE, MEMBER))
                .thenReturn(pledge("PENDING", null, NOW.plusMinutes(5)))
                .thenReturn(pledge("PLEDGED", null, null));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));

        service.confirmWithoutPayment(MEMBER, PLEDGE);

        verify(fundingMapper, never()).addPledged(anyLong(), anyInt(), any());
        verify(pledgeMapper, never()).confirmPledge(anyLong(), anyLong(), any());
        verify(notifications, never()).notifyAfterCommit(anyLong(), any(), any(), any(), any());
    }

    @Test
    void 선점_시간이_지났거나_모집이_끝났으면_확정하지_않는다() {
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("PENDING", null, NOW));
        assertThatThrownBy(() -> service.confirmWithoutPayment(MEMBER, PLEDGE)).hasMessageContaining("결제 시간이 지났어요");
        verify(fundingMapper, never()).addPledged(anyLong(), anyInt(), any());

        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("PENDING", null, NOW.plusMinutes(1)));
        when(fundingMapper.addPledged(FUNDING, 30000, NOW)).thenReturn(0);
        assertThatThrownBy(() -> service.confirmWithoutPayment(MEMBER, PLEDGE)).hasMessageContaining("모집이 끝난");
        verify(pledgeMapper, never()).confirmPledge(anyLong(), anyLong(), any());
    }

    // ---------- 취소·만료 ----------

    @Test
    void 결제한_후원_취소는_모인_금액을_빼고_리워드와_버스_좌석을_돌려주고_환불을_남긴다() {
        PledgeRow pledged = pledge("PLEDGED", BUS, null);
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledged);
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledged);
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("BUS"));
        when(fundingMapper.subtractPledged(FUNDING, 30000, NOW)).thenReturn(1);
        when(pledgeMapper.cancelPledge(PLEDGE, MEMBER, "PLEDGED", NOW)).thenReturn(1);

        service.cancel(MEMBER, PLEDGE);

        InOrder order = inOrder(fundingMapper, pledgeMapper);
        order.verify(fundingMapper).lockById(FUNDING);
        order.verify(fundingMapper).subtractPledged(FUNDING, 30000, NOW);
        order.verify(pledgeMapper).cancelPledge(PLEDGE, MEMBER, "PLEDGED", NOW);
        order.verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        order.verify(pledgeMapper).releaseBusSeats(BUS, 2);
        verify(payments).requestRefund(OrderPaymentType.FUNDING, List.of(PLEDGE), RefundReason.CANCEL);
        verify(notifications).notifyAfterCommit(eq(MEMBER), eq(NotificationType.FUNDING), anyString(), anyString(), any());
    }

    @Test
    void 결제가_진행_중인_결제_대기_후원은_취소하지_않는다() {
        PledgeRow pending = pledge("PENDING", null, NOW.plusMinutes(3));
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pending);
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pending);
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(payments.isPaymentActive(OrderPaymentType.FUNDING, PLEDGE)).thenReturn(true);

        assertThatThrownBy(() -> service.cancel(MEMBER, PLEDGE)).hasMessageContaining("결제를 처리하고 있어요");
        verify(pledgeMapper, never()).cancelPledge(anyLong(), anyLong(), any(), any());
        verify(pledgeMapper, never()).releaseRewardQty(anyLong(), anyInt());
    }

    @Test
    void 결제_전_후원_취소는_수량만_돌려준다() {
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("PENDING", null, NOW.plusMinutes(3)));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledge("PENDING", null, NOW.plusMinutes(3)));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(pledgeMapper.cancelPledge(PLEDGE, MEMBER, "PENDING", NOW)).thenReturn(1);

        service.cancel(MEMBER, PLEDGE);

        verify(fundingMapper, never()).subtractPledged(anyLong(), anyInt(), any());
        verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        verify(pledgeMapper, never()).releaseBusSeats(anyLong(), anyInt());
        verify(payments, never()).requestRefund(any(), any(), any());
        verify(notifications, never()).notifyAfterCommit(anyLong(), any(), any(), any(), any());
    }

    @Test
    void 마감_뒤에는_결제한_후원을_취소할_수_없다() {
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("PLEDGED", null, null));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledge("PLEDGED", null, null));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(fundingMapper.subtractPledged(FUNDING, 30000, NOW)).thenReturn(0);

        assertThatThrownBy(() -> service.cancel(MEMBER, PLEDGE)).hasMessageContaining("모집이 끝나");
        verify(pledgeMapper, never()).cancelPledge(anyLong(), anyLong(), any(), any());
        verify(pledgeMapper, never()).releaseRewardQty(anyLong(), anyInt());
    }

    @Test
    void 이미_끝난_후원은_취소할_수_없다() {
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("REFUNDED", null, null));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledge("REFUNDED", null, null));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));

        assertThatThrownBy(() -> service.cancel(MEMBER, PLEDGE)).hasMessageContaining("이미 취소됐거나");
        verify(pledgeMapper, never()).releaseRewardQty(anyLong(), anyInt());
    }

    @Test
    void 만료는_정산과_같은_순서로_펀딩_행부터_잠그고_후원_리워드_버스_순서로_돌려준다() {
        PledgeRow expired = pledge("PENDING", BUS, NOW.minusMinutes(1));
        when(pledgeMapper.findPledgeById(PLEDGE)).thenReturn(expired);
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("BUS"));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(expired);
        when(pledgeMapper.expirePledge(PLEDGE, NOW)).thenReturn(1);

        assertThat(service.expire(PLEDGE, NOW)).isTrue();

        InOrder order = inOrder(fundingMapper, pledgeMapper);
        order.verify(fundingMapper).lockById(FUNDING);
        order.verify(pledgeMapper).lockPledge(PLEDGE);
        order.verify(pledgeMapper).expirePledge(PLEDGE, NOW);
        order.verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        order.verify(pledgeMapper).releaseBusSeats(BUS, 2);
    }

    @Test
    void 없는_후원은_잠그지_않고_만료하지_않는다() {
        assertThat(service.expire(PLEDGE, NOW)).isFalse();
        verify(fundingMapper, never()).lockById(anyLong());
        verify(pledgeMapper, never()).lockPledge(anyLong());
    }

    @Test
    void 만료는_상태를_바꾼_경우에만_수량을_돌려준다() {
        when(pledgeMapper.findPledgeById(PLEDGE)).thenReturn(pledge("PENDING", BUS, NOW.minusMinutes(1)));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("BUS"));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledge("PENDING", BUS, NOW.minusMinutes(1)));
        when(pledgeMapper.expirePledge(PLEDGE, NOW)).thenReturn(1);

        assertThat(service.expire(PLEDGE, NOW)).isTrue();
        verify(pledgeMapper).releaseRewardQty(REWARD, 2);
        verify(pledgeMapper).releaseBusSeats(BUS, 2);

        when(pledgeMapper.findPledgeById(PLEDGE + 1)).thenReturn(pledge("PLEDGED", null, null));
        when(pledgeMapper.lockPledge(PLEDGE + 1)).thenReturn(pledge("PLEDGED", null, null));
        when(pledgeMapper.expirePledge(PLEDGE + 1, NOW)).thenReturn(0);
        assertThat(service.expire(PLEDGE + 1, NOW)).isFalse();
        verify(pledgeMapper).releaseRewardQty(anyLong(), anyInt());
    }

    @Test
    void 결제가_진행_중이거나_승인된_후원은_만료하지_않는다() {
        when(pledgeMapper.findPledgeById(PLEDGE)).thenReturn(pledge("PENDING", null, NOW.minusMinutes(1)));
        when(fundingMapper.lockById(FUNDING)).thenReturn(open("GOODS"));
        when(pledgeMapper.lockPledge(PLEDGE)).thenReturn(pledge("PENDING", null, NOW.minusMinutes(1)));
        when(payments.isPaymentActive(OrderPaymentType.FUNDING, PLEDGE)).thenReturn(true);

        assertThat(service.expire(PLEDGE, NOW)).isFalse();
        verify(pledgeMapper, never()).expirePledge(anyLong(), any());
        verify(pledgeMapper, never()).releaseRewardQty(anyLong(), anyInt());
    }

    @Test
    void 결제_화면_상태는_본인_후원만_보여_주고_금액은_후원에_저장된_값이다() {
        when(pledgeMapper.findPledge(PLEDGE, MEMBER)).thenReturn(pledge("PENDING", null, NOW.plusMinutes(3)));

        assertThat(service.findOrder(MEMBER, PLEDGE).amount()).isEqualTo(30000);
        assertThat(service.findOrder(MEMBER + 1, PLEDGE)).isNull();
    }
}
