package com.popcon.groupbooking.service;

import com.popcon.common.constant.Policy;
import com.popcon.groupbooking.mapper.GroupBookingMapper;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupHeader;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupRow;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupSeat;
import com.popcon.groupbooking.mapper.GroupBookingMapper.MemberRow;
import com.popcon.groupbooking.mapper.GroupBookingMapper.NewGroup;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.MyReservationMapper.CancelItem;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingMember;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.mapper.TicketingBookingMapper.NewReservation;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.HoldingCountService;
import com.popcon.ticketing.service.SeatReturnService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** [T-20] 그룹 예매 트랜잭션 단위 테스트 (DB 없이 Mapper를 흉내 낸다) */
class GroupBookingWriterTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 20, 0);
    private static final long TICKETING = 5L;
    private static final long EVENT = 7L;
    private static final long LAYOUT = 9L;
    private static final long GROUP = 11L;
    private static final long LEADER = 1L;
    private static final long FRIEND = 2L;

    private GroupBookingMapper groups;
    private TicketingBookingMapper booking;
    private MyReservationMapper reservations;
    private TicketMapper tickets;
    private SeatReturnService seatReturn;
    private HoldingCountService holdingCount;
    private NotificationService notifications;
    private GroupBookingWriter writer;

    @BeforeEach
    void setUp() {
        groups = mock(GroupBookingMapper.class);
        booking = mock(TicketingBookingMapper.class);
        reservations = mock(MyReservationMapper.class);
        tickets = mock(TicketMapper.class);
        seatReturn = mock(SeatReturnService.class);
        holdingCount = mock(HoldingCountService.class);
        notifications = mock(NotificationService.class);
        writer = new GroupBookingWriter(groups, booking, reservations, tickets, seatReturn, holdingCount, notifications);
        when(groups.findTicketingIdByEvent(EVENT)).thenReturn(TICKETING);
        when(booking.findBookingTicketing(TICKETING)).thenReturn(ticketing(4, 99L));
        when(groups.findHeader(GROUP)).thenReturn(new GroupHeader(GROUP, TICKETING, "뮤지컬", 2));
        // Mockito는 Long을 0으로 돌려주므로 "없음"(null)을 직접 정한다
        when(groups.findActiveGroupId(anyLong(), anyLong())).thenReturn(null);
        when(groups.findGroupIdByReservation(anyLong())).thenReturn(null);
        when(booking.findBookingMember(anyLong()))
                .thenAnswer(inv -> new BookingMember(inv.getArgument(0), "ACTIVE", true));
    }

    // ---------- 회원 확인 (정지·탈퇴·이메일 미인증은 그룹 예매도 못 한다) ----------

    @Test
    void 이메일_인증_전이거나_탈퇴한_회원은_그룹을_만들지_못한다() {
        when(booking.findBookingMember(LEADER)).thenReturn(new BookingMember(LEADER, "ACTIVE", false));
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));

        when(booking.findBookingMember(LEADER)).thenReturn(new BookingMember(LEADER, "WITHDRAWN", true));
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(groups, never()).insertGroup(any());
    }

    @Test
    void 정지된_회원은_초대_링크로_참여하지_못한다() {
        when(groups.findGroupByInviteCode("ABCDEFGHJKMN")).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(booking.findBookingMember(FRIEND)).thenReturn(new BookingMember(FRIEND, "SUSPENDED", true));

        assertThatThrownBy(() -> writer.join("ABCDEFGHJKMN", FRIEND, NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verify(groups, never()).insertMember(anyLong(), anyLong(), anyLong(), anyString());
    }

    private static BookingTicketing ticketing(int maxPerMember, Long owner) {
        return new BookingTicketing(TICKETING, EVENT, LAYOUT, NOW.minusHours(1), NOW.plusDays(1), maxPerMember, owner,
                NOW.plusDays(7));
    }

    private static GroupRow group(String status, LocalDateTime expiresAt) {
        return new GroupRow(GROUP, EVENT, LEADER, "ABCDEFGHJKMN", 4, status, expiresAt, NOW.minusMinutes(2), null);
    }

    private static MemberRow member(long id, String role, String status, Long reservationId) {
        return new MemberRow(id, "회원" + id, role, status, null, null, null, reservationId, null, null, NOW);
    }

    private static GroupSeat seat(long id, int column) {
        return new GroupSeat(id, "A" + column, column, 1, "AVAILABLE", 30000);
    }

    // ---------- 만들기·참여 ----------

    @Test
    void 만들면_방장이_참여하고_제한시각은_생성부터_8분이다() {
        doAnswer(inv -> { ((NewGroup) inv.getArgument(0)).groupBookingId = GROUP; return 1; })
                .when(groups).insertGroup(any());

        long id = writer.create(ticketing(4, 99L), LEADER, NOW);

        assertThat(id).isEqualTo(GROUP);
        ArgumentCaptor<NewGroup> captor = ArgumentCaptor.forClass(NewGroup.class);
        verify(groups).insertGroup(captor.capture());
        assertThat(captor.getValue().expiresAt).isEqualTo(NOW.plusMinutes(Policy.GROUP_BOOKING_LIMIT_MINUTES));
        assertThat(captor.getValue().maxMembers).isEqualTo(Policy.GROUP_BOOKING_MAX_MEMBERS);
        assertThat(GroupSeatRules.looksLikeInviteCode(captor.getValue().inviteCode)).isTrue();
        InOrder order = inOrder(booking, holdingCount, groups);
        order.verify(booking).lockMember(LEADER);
        order.verify(holdingCount).ownedSeats(LEADER, EVENT);
        order.verify(groups).insertMember(GROUP, LEADER, EVENT, "LEADER");
    }

    @Test
    void 추첨_회차와_자기_행사는_그룹_예매를_만들_수_없다() {
        when(groups.isLotteryEvent(EVENT)).thenReturn(true);
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("추첨");

        when(groups.isLotteryEvent(EVENT)).thenReturn(false);
        assertThatThrownBy(() -> writer.create(ticketing(4, LEADER), LEADER, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("자기 행사");
        verify(groups, never()).insertGroup(any());
    }

    @Test
    void 이미_한도만큼_가졌으면_만들_수_없다() {
        when(holdingCount.ownedSeats(LEADER, EVENT)).thenReturn(4);
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("4매까지");
        verify(groups, never()).insertGroup(any());
    }

    @Test
    void 같은_회차에_진행중인_그룹이_있으면_만들_수_없다() {
        when(groups.findActiveGroupId(LEADER, EVENT)).thenReturn(3L);
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("다른 그룹");
    }

    @Test
    void 판매_종료_후에는_만들_수_없다() {
        assertThatThrownBy(() -> writer.create(ticketing(4, 99L), LEADER, NOW.plusDays(2)))
                .isInstanceOf(BookingException.class).hasMessageContaining("판매가 종료");
    }

    @Test
    void 정원이_차면_참여할_수_없다() {
        when(groups.findGroupByInviteCode("ABCDEFGHJKMN")).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(groups.countJoined(GROUP)).thenReturn(4);

        assertThatThrownBy(() -> writer.join("ABCDEFGHJKMN", FRIEND, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("정원");
        verify(groups, never()).insertMember(anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test
    void 시간이_지난_그룹에는_참여할_수_없다() {
        when(groups.findGroupByInviteCode("ABCDEFGHJKMN")).thenReturn(group("OPEN", NOW));
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW));
        assertThatThrownBy(() -> writer.join("ABCDEFGHJKMN", FRIEND, NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("모집이 끝난");
    }

    @Test
    void 참여는_그룹행_다음_회원행을_잠그고_나갔던_멤버는_다시_들어온다() {
        when(groups.findGroupByInviteCode("ABCDEFGHJKMN")).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        when(groups.countJoined(GROUP)).thenReturn(1);
        when(groups.findMemberStatus(GROUP, FRIEND)).thenReturn("LEFT");
        when(groups.rejoinMember(GROUP, FRIEND, NOW)).thenReturn(1);

        assertThat(writer.join("ABCDEFGHJKMN", FRIEND, NOW)).isEqualTo(GROUP);

        InOrder order = inOrder(groups, booking);
        order.verify(groups).lockGroup(GROUP);
        order.verify(booking).lockMember(FRIEND);
        order.verify(groups).rejoinMember(GROUP, FRIEND, NOW);
        verify(groups, never()).insertMember(anyLong(), anyLong(), anyLong(), anyString());
    }

    @Test
    void 방장은_나갈_수_없다() {
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW.plusMinutes(5)));
        assertThatThrownBy(() -> writer.leave(GROUP, LEADER)).isInstanceOf(BookingException.class)
                .hasMessageContaining("해산");
    }

    // ---------- 좌석 배정 ----------

    private void openGroupWithTwo() {
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW.plusMinutes(6)));
        when(groups.findMemberStatus(GROUP, LEADER)).thenReturn("JOINED");
        when(groups.findMembers(GROUP)).thenReturn(List.of(member(LEADER, "LEADER", "JOINED", null),
                member(FRIEND, "MEMBER", "JOINED", null), member(3L, "MEMBER", "LEFT", null)));
        when(holdingCount.ownedSeats(anyLong(), eq(EVENT))).thenReturn(1);
    }

    @Test
    void 방장이_붙은_좌석을_고르면_사람마다_예매를_만들고_그룹_제한시각까지_선점한다() {
        openGroupWithTwo();
        when(groups.lockGroupSeats(LAYOUT, List.of(20L, 21L))).thenReturn(List.of(seat(20, 4), seat(21, 3)));
        doAnswer(inv -> {
            NewReservation r = inv.getArgument(0);
            r.reservationId = 100 + r.memberId;
            return 1;
        }).when(booking).insertReservation(any());
        when(booking.holdSeats(any(), anyLong(), any())).thenReturn(1);
        when(groups.assignSeat(anyLong(), anyLong(), anyLong(), anyLong())).thenReturn(1);

        writer.selectSeats(GROUP, LEADER, List.of(21L, 20L, 21L), NOW);

        // 왼쪽 좌석(열 3 = seat 21)이 방장, 그다음(열 4 = seat 20)이 친구
        verify(booking).holdSeats(List.of(21L), LEADER, NOW.plusMinutes(6));
        verify(booking).holdSeats(List.of(20L), FRIEND, NOW.plusMinutes(6));
        verify(groups).assignSeat(GROUP, LEADER, 21L, 101L);
        verify(groups).assignSeat(GROUP, FRIEND, 20L, 102L);
        verify(groups).updateGroupStatus(GROUP, "OPEN", "PAYING", null);
        // 잠금 순서: 그룹 → 회원(오름차순) → 좌석
        InOrder order = inOrder(groups, booking);
        order.verify(groups).lockGroup(GROUP);
        order.verify(booking).lockMember(LEADER);
        order.verify(booking).lockMember(FRIEND);
        order.verify(groups).lockGroupSeats(LAYOUT, List.of(20L, 21L));
        // 방장 말고 친구에게만 커밋 후 알림
        verify(notifications).notifyAfterCommit(eq(FRIEND), eq(NotificationType.GROUP_BOOKING), anyString(),
                startsWith("뮤지컬 2회차 "), eq("/popspot/?tab=ticketing&ticketingId=" + TICKETING));
        verify(notifications, never()).notifyAfterCommit(eq(LEADER), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void 인원수와_좌석수가_다르면_거절한다() {
        openGroupWithTwo();
        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("2명만큼");
        verify(groups, never()).lockGroupSeats(anyLong(), any());
    }

    @Test
    void 떨어진_좌석이나_이미_팔린_좌석은_거절한다() {
        openGroupWithTwo();
        when(groups.lockGroupSeats(LAYOUT, List.of(20L, 21L))).thenReturn(List.of(seat(20, 3), seat(21, 5)));
        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L, 21L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("붙어 있는");

        when(groups.lockGroupSeats(LAYOUT, List.of(20L, 21L)))
                .thenReturn(List.of(seat(20, 3), new GroupSeat(21, "A4", 4, 1, "HOLD", 30000)));
        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L, 21L), NOW))
                .isInstanceOf(BookingException.class).extracting("status").isEqualTo(HttpStatus.CONFLICT);
        verify(booking, never()).insertReservation(any());
    }

    @Test
    void 멤버가_한도를_넘으면_좌석을_배정하지_않는다() {
        openGroupWithTwo();
        when(holdingCount.ownedSeats(FRIEND, EVENT)).thenReturn(5);
        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L, 21L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("회원2님");
        verify(groups, never()).lockGroupSeats(anyLong(), any());
    }

    @Test
    void 그룹을_만든_뒤_추첨_회차로_바뀌었으면_좌석을_배정하지_않는다() {
        // 공통 규칙 6 (GRP-1): 만들 때뿐 아니라 좌석을 고를 때도 다시 본다
        openGroupWithTwo();
        when(groups.isLotteryEvent(EVENT)).thenReturn(true);

        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L, 21L), NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("추첨");
                });
        verify(groups, never()).lockGroupSeats(anyLong(), any());
        verify(booking, never()).insertReservation(any());
    }

    @Test
    void 참여_뒤_정지된_멤버가_있으면_좌석을_배정하지_않는다() {
        // GRP-2: 결제하지 못할 멤버 때문에 그룹 전체가 제한 시간까지 좌석을 묶지 않게 한다
        openGroupWithTwo();
        when(booking.findBookingMember(FRIEND)).thenReturn(new BookingMember(FRIEND, "SUSPENDED", true));

        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L, 21L), NOW))
                .isInstanceOfSatisfying(BookingException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("회원2님").doesNotContain("제한된");
                });
        // 회원 행을 잠근 뒤에 확인한다 (확인과 배정 사이에 상태가 바뀌지 않게)
        InOrder order = inOrder(booking);
        order.verify(booking).lockMember(FRIEND);
        order.verify(booking).findBookingMember(FRIEND);
        verify(groups, never()).lockGroupSeats(anyLong(), any());
        verify(booking, never()).insertReservation(any());
    }

    @Test
    void 방장이_아니면_좌석을_고를_수_없고_혼자서도_고를_수_없다() {
        openGroupWithTwo();
        when(groups.findMemberStatus(GROUP, FRIEND)).thenReturn("JOINED");
        assertThatThrownBy(() -> writer.selectSeats(GROUP, FRIEND, List.of(20L, 21L), NOW))
                .isInstanceOf(BookingException.class).extracting("status").isEqualTo(HttpStatus.FORBIDDEN);

        when(groups.findMembers(GROUP)).thenReturn(List.of(member(LEADER, "LEADER", "JOINED", null)));
        assertThatThrownBy(() -> writer.selectSeats(GROUP, LEADER, List.of(20L), NOW))
                .isInstanceOf(BookingException.class).hasMessageContaining("2명 이상");
    }

    // ---------- 만료 ----------

    private static LockedReservation reservation(long id, long memberId, String status) {
        return new LockedReservation(id, memberId, EVENT, status, 30000);
    }

    @Test
    void 결제가_진행_중인_멤버가_있으면_만료를_미룬다() {
        when(groups.findGroup(GROUP)).thenReturn(group("PAYING", NOW.minusSeconds(1)));
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW.minusSeconds(1)));
        when(groups.findReservationIds(GROUP)).thenReturn(List.of(101L, 102L));
        when(booking.lockReservationSkipLocked(101L)).thenReturn(reservation(101, LEADER, "CONFIRMED"));
        when(booking.lockReservationSkipLocked(102L)).thenReturn(reservation(102, FRIEND, "PENDING"));
        when(booking.isPaymentInProgress(102L)).thenReturn(true);

        assertThat(writer.expire(GROUP, NOW)).isFalse();
        verify(groups, never()).updateGroupStatus(anyLong(), anyString(), anyString(), any());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), any(), anyLong());
    }

    @Test
    void 다른_서버가_예매를_잡고_있으면_다음_차례로_미룬다() {
        when(groups.findGroup(GROUP)).thenReturn(group("PAYING", NOW.minusSeconds(1)));
        when(groups.findReservationIds(GROUP)).thenReturn(List.of(101L));
        when(booking.lockReservationSkipLocked(101L)).thenReturn(null);

        assertThat(writer.expire(GROUP, NOW)).isFalse();
        verify(groups, never()).lockGroup(anyLong());
    }

    @Test
    void 만료되면_선점_좌석은_반환하고_결제한_좌석은_전액_환불_후_반환한다() {
        when(groups.findGroup(GROUP)).thenReturn(group("PAYING", NOW.minusSeconds(1)));
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW.minusSeconds(1)));
        when(groups.findReservationIds(GROUP)).thenReturn(List.of(101L, 102L));
        when(booking.lockReservationSkipLocked(101L)).thenReturn(reservation(101, LEADER, "CONFIRMED"));
        when(booking.lockReservationSkipLocked(102L)).thenReturn(reservation(102, FRIEND, "PENDING"));
        when(groups.findMembers(GROUP)).thenReturn(List.of(member(LEADER, "LEADER", "PAID", 101L),
                member(FRIEND, "MEMBER", "JOINED", 102L)));
        when(booking.findItemSeatIds(102L, "PENDING")).thenReturn(List.of(20L));
        when(reservations.findConfirmedItemIds(101L)).thenReturn(List.of(501L), List.of());
        when(reservations.lockItemsForCancel(101L, List.of(501L)))
                .thenReturn(List.of(new CancelItem(501L, 21L, 30000, "CONFIRMED", 900L, "ISSUED")));
        when(reservations.findPaymentIdForReservation(101L)).thenReturn(77L);

        assertThat(writer.expire(GROUP, NOW)).isTrue();

        verify(booking).lockSeatsByIds(List.of(20L, 21L));
        verify(seatReturn).returnHeldSeats(EVENT, List.of(20L), FRIEND);
        verify(booking).updateReservationStatus(102L, "PENDING", "EXPIRED");
        verify(reservations).insertRefund(77L, "CANCEL", 30000, 0, 101L, null);
        verify(reservations).cancelItems(List.of(501L));
        verify(seatReturn).returnBookedSeats(EVENT, List.of(21L));
        verify(tickets).voidByItems(List.of(501L));
        verify(booking).updateReservationStatus(101L, "CONFIRMED", "CANCELLED");
        verify(groups).failMembers(GROUP);
        verify(groups).updateGroupStatus(GROUP, "PAYING", "FAILED", NOW);
        verify(notifications, times(2)).notifyAfterCommit(anyLong(), eq(NotificationType.GROUP_BOOKING), anyString(),
                anyString(), anyString());
    }

    @Test
    void 좌석_배정_전에_만료되면_그룹만_실패로_끝난다() {
        when(groups.findGroup(GROUP)).thenReturn(group("OPEN", NOW));
        when(groups.lockGroup(GROUP)).thenReturn(group("OPEN", NOW));
        when(groups.findReservationIds(GROUP)).thenReturn(List.of());
        when(groups.findMembers(GROUP)).thenReturn(List.of(member(LEADER, "LEADER", "JOINED", null)));

        assertThat(writer.expire(GROUP, NOW)).isTrue();

        verify(booking, never()).lockSeatsByIds(any());
        verify(groups).updateGroupStatus(GROUP, "OPEN", "FAILED", NOW);
    }

    @Test
    void 예매를_읽는_사이_좌석이_배정됐으면_다음_차례에_다시_본다() {
        when(groups.findGroup(GROUP)).thenReturn(group("OPEN", NOW));
        when(groups.findReservationIds(GROUP)).thenReturn(List.of());
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW));

        assertThat(writer.expire(GROUP, NOW)).isFalse();
        verify(groups, never()).failMembers(anyLong());
    }

    @Test
    void 결제를_시작한_멤버가_있으면_해산할_수_없다() {
        when(groups.findGroup(GROUP)).thenReturn(group("PAYING", NOW.plusMinutes(3)));
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW.plusMinutes(3)));
        when(groups.findMemberStatus(GROUP, LEADER)).thenReturn("JOINED");
        when(groups.findReservationIds(GROUP)).thenReturn(List.of(101L));
        when(booking.lockReservation(101L)).thenReturn(reservation(101, FRIEND, "PENDING"));
        when(booking.isPaymentInProgress(101L)).thenReturn(true);

        assertThatThrownBy(() -> writer.disband(GROUP, LEADER, NOW)).isInstanceOf(BookingException.class)
                .hasMessageContaining("결제를 시작한");
        verify(groups, never()).failMembers(anyLong());
    }

    // ---------- 결제 결과 ----------

    @Test
    void 마지막_멤버가_결제하면_그룹이_완료되고_모두에게_알린다() {
        when(groups.findGroupIdByReservation(102L)).thenReturn(GROUP);
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW.plusMinutes(2)));
        when(groups.countUnpaid(GROUP)).thenReturn(0);
        when(groups.findMembers(GROUP)).thenReturn(List.of(member(LEADER, "LEADER", "PAID", 101L),
                member(FRIEND, "MEMBER", "PAID", 102L)));

        writer.onReservationConfirmed(reservation(102, FRIEND, "PENDING"), NOW);

        verify(groups).markPaid(GROUP, 102L);
        verify(groups).updateGroupStatus(GROUP, "PAYING", "COMPLETED", NOW);
        verify(notifications, times(2)).notifyAfterCommit(anyLong(), eq(NotificationType.GROUP_BOOKING),
                eq("그룹 예매가 완료됐어요"), anyString(), anyString());
    }

    @Test
    void 아직_결제하지_않은_멤버가_있으면_완료하지_않는다() {
        when(groups.findGroupIdByReservation(101L)).thenReturn(GROUP);
        when(groups.lockGroup(GROUP)).thenReturn(group("PAYING", NOW.plusMinutes(2)));
        when(groups.countUnpaid(GROUP)).thenReturn(1);

        writer.onReservationConfirmed(reservation(101, LEADER, "PENDING"), NOW);

        verify(groups).markPaid(GROUP, 101L);
        verify(groups, never()).updateGroupStatus(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void 그룹_예매가_아닌_예매는_건드리지_않는다() {
        writer.onReservationConfirmed(reservation(55, LEADER, "PENDING"), NOW);
        writer.onReservationReleased(reservation(55, LEADER, "PENDING"), "CANCELLED", NOW);
        verify(groups, never()).lockGroup(anyLong());
        verify(groups, never()).pullExpiry(anyLong(), any());
    }

    @Test
    void 멤버_결제가_실패하면_만료_시각을_당긴다() {
        when(groups.findGroupIdByReservation(102L)).thenReturn(GROUP);
        when(groups.pullExpiry(GROUP, NOW)).thenReturn(1);

        writer.onReservationReleased(reservation(102, FRIEND, "PENDING"), "CANCELLED", NOW);

        verify(groups).pullExpiry(GROUP, NOW);
        verify(groups, never()).updateGroupStatus(anyLong(), anyString(), anyString(), any());
    }

    @Test
    void 초대_코드가_겹치면_새_코드로_다시_만든다() {
        doAnswer(new org.mockito.stubbing.Answer<Integer>() {
            int calls;
            @Override
            public Integer answer(org.mockito.invocation.InvocationOnMock inv) {
                if (calls++ == 0) throw new org.springframework.dao.DuplicateKeyException("uk_group_booking_invite");
                ((NewGroup) inv.getArgument(0)).groupBookingId = GROUP;
                return 1;
            }
        }).when(groups).insertGroup(any());

        assertThat(writer.create(ticketing(4, 99L), LEADER, NOW)).isEqualTo(GROUP);
        verify(groups, times(2)).insertGroup(any());
        verify(holdingCount).ownedSeats(LEADER, EVENT);
        verify(booking, never()).holdSeats(any(), anyLong(), any());
        verify(seatReturn, never()).returnHeldSeats(anyLong(), any(), anyLong());
    }
}
