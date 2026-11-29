package com.popcon.groupbooking.service;

import com.popcon.common.constant.Policy;
import com.popcon.groupbooking.dto.GroupBookingDtos.GroupMemberView;
import com.popcon.groupbooking.dto.GroupBookingDtos.GroupView;
import com.popcon.groupbooking.dto.GroupBookingDtos.InvitePreview;
import com.popcon.groupbooking.dto.GroupBookingDtos.MySeat;
import com.popcon.groupbooking.mapper.GroupBookingMapper;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupHeader;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupRow;
import com.popcon.groupbooking.mapper.GroupBookingMapper.MemberRow;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.repository.BookingGuardRepository;
import com.popcon.ticketing.repository.TicketingWaitingRoomRepository;
import com.popcon.ticketing.service.BookingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * [T-20] 그룹 예매 화면용 서비스. Redis로 빠르게 거른 뒤(선점 요청 빈도, 대기실 입장) DB 트랜잭션(GroupBookingWriter)을 부른다.
 * 결제는 각 멤버가 자기 예매 ID로 기존 결제 API(T-07)를 쓴다.
 */
@Service
@Profile("cluster")
public class GroupBookingService {
    private final GroupBookingMapper groups;
    private final TicketingBookingMapper booking;
    private final GroupBookingWriter writer;
    private final TicketingWaitingRoomRepository waitingRoom;
    private final BookingGuardRepository guard;

    /** [T-07] 테스트 환경 전용 결제 건너뛰기를 화면에 알릴지 */
    @Value("${popcon.payment.allow-skip:false}")
    private boolean paymentSkipAllowed;

    public GroupBookingService(GroupBookingMapper groups, TicketingBookingMapper booking, GroupBookingWriter writer,
                               TicketingWaitingRoomRepository waitingRoom, BookingGuardRepository guard) {
        this.groups = groups;
        this.booking = booking;
        this.writer = writer;
        this.waitingRoom = waitingRoom;
        this.guard = guard;
    }

    public GroupView create(long ticketingId, long memberId) {
        BookingTicketing ticketing = booking.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        LocalDateTime now = now();
        long groupId = writer.create(ticketing, memberId, now);
        return view(groupId, memberId);
    }

    /** 이 회차에서 진행 중인 내 그룹, 없으면 마지막 그룹 (결과 확인용). 한 번도 없으면 null */
    public GroupView mine(long ticketingId, long memberId) {
        BookingTicketing ticketing = booking.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        Long groupId = groups.findActiveGroupId(memberId, ticketing.eventId());
        if (groupId == null) groupId = groups.findLatestGroupId(memberId, ticketing.eventId());
        return groupId == null ? null : view(groupId, memberId);
    }

    public InvitePreview preview(String inviteCode, long memberId) {
        GroupRow group = findByInvite(inviteCode);
        GroupHeader header = groups.findHeader(group.groupBookingId());
        List<MemberRow> members = groups.findMembers(group.groupBookingId());
        String leader = members.stream().filter(m -> "LEADER".equals(m.role())).map(MemberRow::nickname)
                .findFirst().orElse("");
        int joined = (int) members.stream().filter(m -> isActive(m.status())).count();
        boolean me = members.stream().anyMatch(m -> m.memberId() == memberId && isActive(m.status()));
        return new InvitePreview(header.ticketingId(), header.eventTitle(), leader, joined, group.maxMembers(),
                group.status(), group.expiresAt(), now(), me);
    }

    public GroupView join(String inviteCode, long memberId) {
        GroupRow group = findByInvite(inviteCode);
        long groupId = writer.join(group.inviteCode(), memberId, now());
        return view(groupId, memberId);
    }

    public void leave(long groupId, long memberId) {
        writer.leave(groupId, memberId);
    }

    public GroupView disband(long groupId, long memberId) {
        writer.disband(groupId, memberId, now());
        return view(groupId, memberId);
    }

    /** 방장의 좌석 선택. 개인 선점과 같이 요청 빈도 제한과 대기실(T-18) 입장 확인을 거친다 */
    public GroupView selectSeats(long groupId, long memberId, List<Long> seatIds) {
        long nowMillis = System.currentTimeMillis();
        if (!guard.tryAcquireHoldRate(memberId, nowMillis)) {
            throw new BookingException(HttpStatus.TOO_MANY_REQUESTS,
                    "좌석 선택 요청이 너무 잦아요. " + Policy.HOLD_RATE_LIMIT_WINDOW_SECONDS + "초 뒤에 다시 시도해 주세요.");
        }
        GroupRow group = groups.findGroup(groupId);
        if (group == null) throw notFound();
        Long ticketingId = groups.findTicketingIdByEvent(group.eventId());
        // TODO(확인 필요): 그룹 예매도 대기실 입장 뒤에만 좌석을 고르게 했다 (개인 예매와 공정성). 멤버 참여는 대기실 없이 된다
        if (ticketingId == null || !waitingRoom.isAdmitted(ticketingId, memberId, nowMillis)) {
            throw new BookingException(HttpStatus.FORBIDDEN, "입장 시간이 지났어요. 대기실에서 다시 입장해 주세요.");
        }
        writer.selectSeats(groupId, memberId, seatIds, now());
        return view(groupId, memberId);
    }

    /** 참여한 적 있는 회원만 본다 (나간 회원도 결과는 볼 수 있다) */
    public GroupView view(long groupId, long memberId) {
        GroupRow group = groups.findGroup(groupId);
        if (group == null) throw notFound();
        List<MemberRow> members = groups.findMembers(groupId);
        MemberRow mine = members.stream().filter(m -> m.memberId() == memberId).findFirst().orElseThrow(GroupBookingService::notFound);
        GroupHeader header = groups.findHeader(groupId);
        LocalDateTime showStartsAt = booking.findShowStartsAtByEvent(group.eventId());

        List<GroupMemberView> memberViews = members.stream()
                .filter(m -> !"LEFT".equals(m.status()))
                .map(m -> new GroupMemberView(m.nickname(), m.role(), m.status(), m.seatId(), m.seatName(),
                        "PAID".equals(m.status()) || "CONFIRMED".equals(m.reservationStatus()), m.memberId() == memberId))
                .toList();
        MySeat mySeat = mine.reservationId() == null || mine.seatId() == null ? null
                : new MySeat(mine.reservationId(), mine.seatId(), mine.seatName(),
                        mine.seatPrice() == null ? 0 : mine.seatPrice(), mine.reservationStatus(), mine.paymentStatus());
        return new GroupView(groupId, header.ticketingId(), header.eventTitle(), group.inviteCode(), group.status(),
                group.maxMembers(), Policy.GROUP_BOOKING_MIN_MEMBERS, group.expiresAt(), now(),
                group.leaderMemberId() == memberId, mine.status(), memberViews, mySeat,
                showStartsAt == null ? null : showStartsAt.minusHours(Policy.CANCEL_DEADLINE_HOURS), paymentSkipAllowed);
    }

    private GroupRow findByInvite(String inviteCode) {
        String code = inviteCode == null ? null : inviteCode.trim().toUpperCase();
        GroupRow group = GroupSeatRules.looksLikeInviteCode(code) ? groups.findGroupByInviteCode(code) : null;
        if (group == null) throw new BookingException(HttpStatus.NOT_FOUND, "초대 링크가 올바르지 않아요.");
        return group;
    }

    private static boolean isActive(String status) {
        return "JOINED".equals(status) || "PAID".equals(status);
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }

    private static BookingException notFound() {
        return new BookingException(HttpStatus.NOT_FOUND, "그룹을 찾을 수 없어요.");
    }
}
