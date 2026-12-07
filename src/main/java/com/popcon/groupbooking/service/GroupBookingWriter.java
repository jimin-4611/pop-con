package com.popcon.groupbooking.service;

import com.popcon.common.constant.Policy;
import com.popcon.groupbooking.mapper.GroupBookingMapper;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupHeader;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupRow;
import com.popcon.groupbooking.mapper.GroupBookingMapper.GroupSeat;
import com.popcon.groupbooking.mapper.GroupBookingMapper.MemberRow;
import com.popcon.groupbooking.mapper.GroupBookingMapper.NewGroup;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.mapper.MyReservationMapper;
import com.popcon.ticketing.mapper.MyReservationMapper.CancelItem;
import com.popcon.ticketing.mapper.TicketMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper;
import com.popcon.ticketing.mapper.TicketingBookingMapper.BookingTicketing;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedReservation;
import com.popcon.ticketing.mapper.TicketingBookingMapper.LockedSeat;
import com.popcon.ticketing.mapper.TicketingBookingMapper.NewReservation;
import com.popcon.ticketing.service.BookingException;
import com.popcon.ticketing.service.BookingMemberGate;
import com.popcon.ticketing.service.HoldingCountService;
import com.popcon.ticketing.service.SeatReturnService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * [T-20] 그룹 예매 트랜잭션.
 * 방장이 세션을 만들고(초대 코드) → 멤버가 참여 → 방장이 인원수만큼 붙은 좌석을 고르면 사람마다 예매(PENDING)를 만들어
 * 좌석을 그 사람 이름으로 선점한다 → 각자 기존 결제 흐름(T-07)으로 자기 좌석을 결제 → 모두 결제하면 COMPLETED.
 * 제한 시간(생성 + 8분) 안에 모두 결제하지 못하면 그룹 전체가 실패하고, 선점 좌석은 반환·결제한 좌석은 환불 후 반환한다 (T-13).
 *
 * <p>잠금 순서 (교착 방지)
 * <ul>
 *   <li>참여·좌석 배정: 그룹 행 → 회원 행(member_id 오름차순) → 좌석(seat_id 오름차순). 개인 선점(T-06)의 회원 → 좌석 순서와 맞다.</li>
 *   <li>만료·해산: 예매 행(reservation_id 오름차순) → 그룹 행 → 좌석별 예매·티켓 → 좌석(seat_id 오름차순).</li>
 *   <li>결제 결과(확정·실패): 예매 행 → 좌석 → 그룹 행. 만료와 같은 예매 행을 먼저 잡으므로 서로 기다리기만 한다.
 *       만료 스케줄러는 예매 행을 SKIP LOCKED로 잡고, 잡지 못하면 다음 차례로 미룬다.</li>
 * </ul>
 */
@Service
@Profile("cluster")
public class GroupBookingWriter {
    private static final Logger log = LoggerFactory.getLogger(GroupBookingWriter.class);
    private static final int INVITE_CODE_ATTEMPTS = 3;
    private static final Set<String> ACTIVE = Set.of("OPEN", "PAYING");

    private final GroupBookingMapper groups;
    private final TicketingBookingMapper booking;
    private final MyReservationMapper reservations;
    private final TicketMapper tickets;
    private final SeatReturnService seatReturn;
    private final HoldingCountService holdingCount;
    private final NotificationService notifications;

    public GroupBookingWriter(GroupBookingMapper groups, TicketingBookingMapper booking,
                              MyReservationMapper reservations, TicketMapper tickets, SeatReturnService seatReturn,
                              HoldingCountService holdingCount, NotificationService notifications) {
        this.groups = groups;
        this.booking = booking;
        this.reservations = reservations;
        this.tickets = tickets;
        this.seatReturn = seatReturn;
        this.holdingCount = holdingCount;
        this.notifications = notifications;
    }

    /** 방장이 세션을 만든다. 방장도 한 자리를 차지하므로 매수 제한을 1매 더해 검사한다 */
    @Transactional
    public long create(BookingTicketing ticketing, long memberId, LocalDateTime now) {
        requireGroupSale(ticketing, memberId, now);
        booking.lockMember(memberId);
        BookingMemberGate.requireBookable(booking, memberId);
        requireNoOtherGroup(memberId, ticketing.eventId());
        requireRoomForOne(memberId, ticketing);

        NewGroup group = insertGroup(ticketing.eventId(), memberId, now.plusMinutes(Policy.GROUP_BOOKING_LIMIT_MINUTES));
        insertMember(group.groupBookingId, memberId, ticketing.eventId(), "LEADER");
        log.info("[T-20] 그룹 예매 생성 groupId={} eventId={} leader={}", group.groupBookingId, ticketing.eventId(), memberId);
        return group.groupBookingId;
    }

    /** 초대 코드로 참여. 이미 참여 중이면 그대로 돌려준다 */
    @Transactional
    public long join(String inviteCode, long memberId, LocalDateTime now) {
        GroupRow found = groups.findGroupByInviteCode(inviteCode);
        if (found == null) throw new BookingException(HttpStatus.NOT_FOUND, "초대 링크가 올바르지 않아요.");
        GroupRow group = groups.lockGroup(found.groupBookingId());
        String myStatus = groups.findMemberStatus(group.groupBookingId(), memberId);
        if ("JOINED".equals(myStatus) || "PAID".equals(myStatus)) return group.groupBookingId();
        if (!"OPEN".equals(group.status()) || !now.isBefore(group.expiresAt())) {
            throw new BookingException(HttpStatus.CONFLICT, "모집이 끝난 그룹이에요.");
        }
        BookingTicketing ticketing = ticketingOf(group.eventId());
        requireGroupSale(ticketing, memberId, now);
        if (groups.countJoined(group.groupBookingId()) >= group.maxMembers()) {
            throw new BookingException(HttpStatus.CONFLICT, "정원(" + group.maxMembers() + "명)이 다 찼어요.");
        }
        booking.lockMember(memberId);
        BookingMemberGate.requireBookable(booking, memberId);
        requireNoOtherGroup(memberId, group.eventId());
        requireRoomForOne(memberId, ticketing);

        if (myStatus == null) {
            insertMember(group.groupBookingId(), memberId, group.eventId(), "MEMBER");
        } else if (groups.rejoinMember(group.groupBookingId(), memberId, now) != 1) {
            throw new BookingException(HttpStatus.CONFLICT, "이 그룹에 다시 참여할 수 없어요.");
        }
        log.info("[T-20] 그룹 예매 참여 groupId={} member={}", group.groupBookingId(), memberId);
        return group.groupBookingId();
    }

    /** 좌석 배정 전에만 나갈 수 있다. 방장은 나가지 않고 해산한다 */
    @Transactional
    public void leave(long groupId, long memberId) {
        GroupRow group = groups.lockGroup(groupId);
        if (group == null) throw notFound();
        if (group.leaderMemberId() == memberId) {
            throw new BookingException(HttpStatus.CONFLICT, "방장은 나갈 수 없어요. 그룹을 해산해 주세요.");
        }
        if (!"OPEN".equals(group.status())) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "좌석이 정해진 뒤에는 나갈 수 없어요. 결제하지 않으면 제한 시간이 지나 자동으로 정리돼요.");
        }
        if (groups.leaveMember(groupId, memberId) != 1) {
            throw new BookingException(HttpStatus.NOT_FOUND, "참여 중인 그룹이 아니에요.");
        }
    }

    /** 방장이 해산. 결제를 시작한 멤버가 없을 때만 (결제한 돈이 있으면 제한 시간 만료로 정리한다) */
    @Transactional
    public void disband(long groupId, long memberId, LocalDateTime now) {
        GroupRow group = groups.findGroup(groupId);
        if (group == null || groups.findMemberStatus(groupId, memberId) == null) throw notFound();
        if (group.leaderMemberId() != memberId) {
            throw new BookingException(HttpStatus.FORBIDDEN, "방장만 그룹을 해산할 수 있어요.");
        }
        if (!ACTIVE.contains(group.status())) throw new BookingException(HttpStatus.CONFLICT, "이미 끝난 그룹이에요.");

        List<LockedReservation> locked = new ArrayList<>();
        for (long reservationId : groups.findReservationIds(groupId)) {
            locked.add(booking.lockReservation(reservationId));
        }
        GroupRow current = groups.lockGroup(groupId);
        if (!current.status().equals(group.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "그룹 상태가 바뀌었어요. 다시 확인해 주세요.");
        }
        boolean paymentStarted = locked.stream().anyMatch(r -> "CONFIRMED".equals(r.status())
                || ("PENDING".equals(r.status()) && booking.isPaymentInProgress(r.reservationId())));
        if (paymentStarted) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "이미 결제를 시작한 멤버가 있어 해산할 수 없어요. 제한 시간 안에 모두 결제하지 않으면 자동으로 취소돼요.");
        }
        close(current, locked, "CANCELLED", now);
    }

    /**
     * 방장이 참여 인원수만큼 같은 줄에 붙은 좌석을 고른다. 왼쪽 좌석부터 참여 순서대로 배정하고,
     * 사람마다 예매(PENDING)를 만들어 그 사람 이름으로 그룹 제한 시각까지 선점한다 (각자 결제하도록).
     */
    @Transactional
    public void selectSeats(long groupId, long memberId, List<Long> requestedSeatIds, LocalDateTime now) {
        GroupRow group = groups.lockGroup(groupId);
        if (group == null || groups.findMemberStatus(groupId, memberId) == null) throw notFound();
        if (group.leaderMemberId() != memberId) throw new BookingException(HttpStatus.FORBIDDEN, "방장만 좌석을 고를 수 있어요.");
        if (!"OPEN".equals(group.status())) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 좌석을 정했거나 끝난 그룹이에요.");
        }
        if (!now.isBefore(group.expiresAt())) throw new BookingException(HttpStatus.CONFLICT, "그룹 예매 시간이 지났어요.");
        BookingTicketing ticketing = ticketingOf(group.eventId());
        requireOnSale(ticketing, now);
        // 공통 규칙 6: 그룹을 만든 뒤 추첨 판매로 바뀌었을 수 있다 (추첨 설정 저장은 진행 중인 그룹을 잠가 확인한다)
        if (groups.isLotteryEvent(group.eventId())) {
            throw new BookingException(HttpStatus.CONFLICT, "추첨 회차는 그룹 예매를 쓸 수 없어요.");
        }

        List<MemberRow> members = groups.findMembers(groupId).stream().filter(m -> "JOINED".equals(m.status())).toList();
        if (members.size() < Policy.GROUP_BOOKING_MIN_MEMBERS) {
            throw new BookingException(HttpStatus.CONFLICT,
                    Policy.GROUP_BOOKING_MIN_MEMBERS + "명 이상 모여야 좌석을 고를 수 있어요.");
        }
        List<Long> seatIds = requestedSeatIds == null ? List.of()
                : requestedSeatIds.stream().distinct().sorted().toList();
        if (seatIds.size() != members.size()) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "참여한 " + members.size() + "명만큼 좌석을 골라 주세요.");
        }

        // 공통 규칙 4: 사람마다 한도를 다시 본다. 회원 행은 member_id 오름차순으로 잠근다 (개인 선점과 같은 줄에 선다)
        members.stream().map(MemberRow::memberId).sorted().forEach(booking::lockMember);
        for (MemberRow member : members) {
            // 참여 뒤 정지·탈퇴된 멤버가 있으면 그 사람은 결제할 수 없어 그룹 전체가 제한 시간까지 좌석만 묶는다
            requireBookable(member);
            // 이 그룹의 자리(1매)는 이미 포함돼 있다
            if (holdingCount.ownedSeats(member.memberId(), group.eventId()) > ticketing.maxPerMember()) {
                throw new BookingException(HttpStatus.CONFLICT, member.nickname() + "님은 이미 1인 "
                        + ticketing.maxPerMember() + "매를 가지고 있어 좌석을 배정할 수 없어요.");
            }
        }

        List<GroupSeat> seats = groups.lockGroupSeats(ticketing.layoutId(), seatIds);
        if (seats.size() != seatIds.size()) throw new BookingException(HttpStatus.BAD_REQUEST, "이 행사의 좌석이 아니에요.");
        if (seats.stream().anyMatch(seat -> !"AVAILABLE".equals(seat.status()))) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 다른 분이 선택한 좌석이 있어요.");
        }
        if (!GroupSeatRules.isAdjacentRow(seats)) {
            throw new BookingException(HttpStatus.BAD_REQUEST, "같은 줄에 붙어 있는 좌석을 골라 주세요.");
        }

        List<GroupSeat> ordered = GroupSeatRules.leftToRight(seats);
        Map<Long, String> seatNameByMember = new LinkedHashMap<>();
        for (int i = 0; i < members.size(); i++) {
            MemberRow member = members.get(i);
            GroupSeat seat = ordered.get(i);
            var reservation = new NewReservation(member.memberId(), group.eventId(), seat.price());
            booking.insertReservation(reservation);
            booking.insertReservationItems(reservation.reservationId, group.eventId(), ticketing.layoutId(),
                    List.of(new LockedSeat(seat.seatId(), seat.status(), null, null, seat.price())));
            if (booking.holdSeats(List.of(seat.seatId()), member.memberId(), group.expiresAt()) != 1) {
                throw new IllegalStateException("잠근 좌석을 선점하지 못했습니다: " + seat.seatId());
            }
            if (groups.assignSeat(groupId, member.memberId(), seat.seatId(), reservation.reservationId) != 1) {
                throw new IllegalStateException("그룹 참여자에게 좌석을 배정하지 못했습니다: " + member.memberId());
            }
            seatNameByMember.put(member.memberId(), seat.name());
        }
        groups.updateGroupStatus(groupId, "OPEN", "PAYING", null);
        log.info("[T-20] 그룹 좌석 배정 groupId={} seats={}", groupId, seatIds);

        GroupHeader header = groups.findHeader(groupId);
        seatNameByMember.forEach((member, seatName) -> {
            if (member != memberId) {
                notify(member, header, "그룹 예매 좌석이 정해졌어요",
                        eventName(header) + " " + seatName + " 좌석이에요. 제한 시간 안에 결제해 주세요.");
            }
        });
    }

    /**
     * 제한 시각이 지난 그룹 정리. 결제가 진행 중인(결과가 불명확한) 예매가 있으면 결과가 올 때까지 미룬다.
     * @return 정리했으면 true. 다른 서버가 처리 중이거나 아직 기다려야 하면 false
     */
    @Transactional
    public boolean expire(long groupId, LocalDateTime now) {
        GroupRow group = groups.findGroup(groupId);
        if (group == null || !ACTIVE.contains(group.status()) || group.expiresAt().isAfter(now)) return false;
        List<LockedReservation> locked = new ArrayList<>();
        for (long reservationId : groups.findReservationIds(groupId)) {
            LockedReservation reservation = booking.lockReservationSkipLocked(reservationId);
            if (reservation == null) return false;
            locked.add(reservation);
        }
        GroupRow current = groups.lockGroup(groupId);
        // 예매 행을 읽은 뒤 좌석 배정(OPEN → PAYING)이 끝났으면 예매 목록이 달라졌으니 다음 차례에 다시 본다
        if (!current.status().equals(group.status()) || current.expiresAt().isAfter(now)) return false;
        for (LockedReservation reservation : locked) {
            if ("PENDING".equals(reservation.status()) && booking.isPaymentInProgress(reservation.reservationId())) {
                log.info("[T-20] 결제 결과 대기로 그룹 만료 보류 groupId={} reservationId={}", groupId, reservation.reservationId());
                return false;
            }
        }
        // 모두 결제했는데 완료 처리를 놓친 그룹(결제 확정 메시지 동시 처리 등)은 실패·환불로 돌리지 않고 완료한다
        if ("PAYING".equals(current.status()) && !locked.isEmpty()
                && locked.stream().allMatch(reservation -> "CONFIRMED".equals(reservation.status()))
                && groups.countUnpaid(groupId) == 0) {
            complete(groupId, now);
            return true;
        }
        close(current, locked, "FAILED", now);
        return true;
    }

    /** [T-08] 멤버 한 명의 결제가 확정됨. 모두 결제했으면 그룹 완료. ReservationStateService 트랜잭션 안에서 불린다 */
    @Transactional
    public void onReservationConfirmed(LockedReservation reservation, LocalDateTime now) {
        Long groupId = groups.findGroupIdByReservation(reservation.reservationId());
        if (groupId == null) return;
        GroupRow group = groups.lockGroup(groupId);
        if (!"PAYING".equals(group.status())) {
            // 만료는 결제 진행 중인 예매를 기다리고, 결제 서버는 PENDING 예매만 승인하므로 원래는 오지 않는다
            // TODO(확인 필요): 끝난 그룹의 결제가 승인된 경우 자동 환불 정책 (T-08의 같은 TODO와 함께 정한다)
            log.error("[T-20] 끝난 그룹({})의 예매가 확정됨. 환불 확인 필요 groupId={} reservationId={}",
                    group.status(), groupId, reservation.reservationId());
            return;
        }
        groups.markPaid(groupId, reservation.reservationId());
        if (groups.countUnpaid(groupId) > 0) return;
        complete(groupId, now);
    }

    /** 모든 멤버가 결제한 그룹을 완료하고 알린다. 그룹 행을 잠근 트랜잭션 안에서 부른다 */
    private void complete(long groupId, LocalDateTime now) {
        groups.updateGroupStatus(groupId, "PAYING", "COMPLETED", now);
        log.info("[T-20] 그룹 예매 완료 groupId={}", groupId);
        GroupHeader header = groups.findHeader(groupId);
        for (MemberRow member : groups.findMembers(groupId)) {
            // countUnpaid(잠금 읽기)가 0이면 남은 멤버는 모두 결제했다. findMembers는 스냅샷이라 다른 멤버가 JOINED로 보일 수 있다
            if ("PAID".equals(member.status()) || "JOINED".equals(member.status())) {
                notify(member.memberId(), header, "그룹 예매가 완료됐어요",
                        eventName(header) + " 모든 멤버가 결제를 마쳤어요. 내 티켓에서 QR을 확인하세요.");
            }
        }
    }

    /** [T-08] 멤버의 결제가 실패해 좌석이 반환됨. 그룹이 완료될 수 없으니 만료 시각을 당겨 바로 정리되게 한다 */
    @Transactional
    public void onReservationReleased(LockedReservation reservation, String status, LocalDateTime now) {
        Long groupId = groups.findGroupIdByReservation(reservation.reservationId());
        if (groupId == null) return;
        if (groups.pullExpiry(groupId, now) > 0) {
            log.info("[T-20] 멤버 결제 실패로 그룹 조기 종료 예정 groupId={} reservationId={} status={}",
                    groupId, reservation.reservationId(), status);
        }
    }

    /**
     * 그룹을 끝낸다 (FAILED: 시간 초과, CANCELLED: 해산). 예매 행은 이미 잠겨 있다.
     * 선점 좌석은 반환(T-13, 대기열 배정 먼저), 결제한 좌석은 전액 환불 기록 → 좌석별 예매 취소 → 반환 → 티켓 무효.
     */
    private void close(GroupRow group, List<LockedReservation> locked, String to, LocalDateTime now) {
        String reservationTo = "FAILED".equals(to) ? "EXPIRED" : "CANCELLED";
        List<Long> notifyMembers = groups.findMembers(group.groupBookingId()).stream()
                .filter(m -> "JOINED".equals(m.status()) || "PAID".equals(m.status())).map(MemberRow::memberId).toList();

        Map<LockedReservation, List<Long>> held = new LinkedHashMap<>();
        Map<LockedReservation, List<CancelItem>> paid = new LinkedHashMap<>();
        for (LockedReservation reservation : locked) {
            if ("PENDING".equals(reservation.status())) {
                held.put(reservation, booking.findItemSeatIds(reservation.reservationId(), "PENDING"));
            } else if ("CONFIRMED".equals(reservation.status())) {
                List<Long> itemIds = reservations.findConfirmedItemIds(reservation.reservationId());
                if (itemIds.isEmpty()) continue;
                List<CancelItem> items = reservations.lockItemsForCancel(reservation.reservationId(), itemIds);
                if (items.stream().anyMatch(i -> "TRANSFERRING".equals(i.ticketStatus()) || "USED".equals(i.ticketStatus()))) {
                    // TODO(확인 필요): 그룹이 끝나기 전에 양도를 시작했거나 입장한 티켓. 지금은 건드리지 않고 운영자가 확인한다
                    log.error("[T-20] 양도 중·입장한 티켓이 있어 그룹 실패 환불을 건너뜀 groupId={} reservationId={}",
                            group.groupBookingId(), reservation.reservationId());
                    continue;
                }
                paid.put(reservation, items);
            }
        }
        // 좌석은 한 번에 seat_id 오름차순으로 잠근다 (사람별로 나눠 잠그면 순서가 섞인다)
        List<Long> allSeats = new ArrayList<>();
        held.values().forEach(allSeats::addAll);
        paid.values().forEach(items -> items.forEach(item -> allSeats.add(item.seatId())));
        if (!allSeats.isEmpty()) booking.lockSeatsByIds(allSeats.stream().sorted().toList());

        held.forEach((reservation, seatIds) -> {
            seatReturn.returnHeldSeats(group.eventId(), seatIds, reservation.memberId());
            booking.updateItemStatus(reservation.reservationId(), "PENDING", reservationTo);
            booking.updateReservationStatus(reservation.reservationId(), "PENDING", reservationTo);
        });
        paid.forEach((reservation, items) -> refundWhole(group, reservation, items));

        groups.failMembers(group.groupBookingId());
        groups.updateGroupStatus(group.groupBookingId(), group.status(), to, now);
        log.info("[T-20] 그룹 예매 종료 groupId={} status={} held={} refunded={}",
                group.groupBookingId(), to, held.size(), paid.size());

        GroupHeader header = groups.findHeader(group.groupBookingId());
        String body = "FAILED".equals(to)
                ? eventName(header) + " 제한 시간 안에 모두 결제하지 못해 좌석이 반환됐어요. 결제한 금액은 전액 환불돼요."
                : eventName(header) + " 방장이 그룹을 해산했어요.";
        for (long member : notifyMembers) notify(member, header, "그룹 예매가 취소됐어요", body);
    }

    /** 그룹 실패로 결제한 좌석을 수수료 없이 환불한다. 결제 서버가 환불 기록을 가져가 PG 취소를 한다 (T-10과 같은 경로) */
    private void refundWhole(GroupRow group, LockedReservation reservation, List<CancelItem> items) {
        Long paymentId = reservations.findPaymentIdForReservation(reservation.reservationId());
        if (paymentId == null) {
            log.error("[T-20] 확정 예매의 승인 결제가 없어 환불하지 못함 groupId={} reservationId={}",
                    group.groupBookingId(), reservation.reservationId());
            return;
        }
        int amount = items.stream().mapToInt(CancelItem::unitPrice).sum();
        // TODO(확인 필요): 그룹 실패 환불을 따로 구분할 사유 코드. payment_refund.reason CHECK에 맞춰 지금은 CANCEL을 쓴다
        reservations.insertRefund(paymentId, "CANCEL", amount, 0, reservation.reservationId(), null);
        List<Long> itemIds = items.stream().map(CancelItem::reservationItemId).toList();
        reservations.cancelItems(itemIds);
        seatReturn.returnBookedSeats(group.eventId(), items.stream().map(CancelItem::seatId).toList());
        tickets.voidByItems(itemIds);
        if (reservations.findConfirmedItemIds(reservation.reservationId()).isEmpty()) {
            booking.updateReservationStatus(reservation.reservationId(), "CONFIRMED", "CANCELLED");
        }
    }

    /** [P][T] 알림 문구의 행사 이름 (회차 행사면 "제목 n회차") */
    private static String eventName(GroupHeader header) {
        return EventLabel.withRound(header.eventTitle(), header.roundNo());
    }

    private void notify(long memberId, GroupHeader header, String title, String body) {
        notifications.notifyAfterCommit(memberId, NotificationType.GROUP_BOOKING, title, body,
                "/popspot/?tab=ticketing&ticketingId=" + header.ticketingId());
    }

    private NewGroup insertGroup(long eventId, long leaderId, LocalDateTime expiresAt) {
        for (int attempt = 1; ; attempt++) {
            NewGroup group = new NewGroup(eventId, leaderId, GroupSeatRules.newInviteCode(),
                    Policy.GROUP_BOOKING_MAX_MEMBERS, expiresAt);
            try {
                groups.insertGroup(group);
                return group;
            } catch (DuplicateKeyException e) {
                // 초대 코드가 겹친 경우 (31^12가지라 거의 없다). 새 코드로 다시
                if (attempt >= INVITE_CODE_ATTEMPTS) throw e;
            }
        }
    }

    private void insertMember(long groupId, long memberId, long eventId, String role) {
        try {
            groups.insertMember(groupId, memberId, eventId, role);
        } catch (DuplicateKeyException e) {
            // uk_group_member_active_event: 회원 행을 잠그고 확인했으므로 원래는 오지 않는다
            throw otherGroup();
        }
    }

    /** 좌석 배정 때 멤버마다 다시 확인한다. 방장 자신의 문제로 읽히지 않게 누구인지 밝히고, 남의 계정 상태는 알리지 않는다 */
    private void requireBookable(MemberRow member) {
        try {
            BookingMemberGate.requireBookable(booking, member.memberId());
        } catch (BookingException e) {
            throw new BookingException(HttpStatus.CONFLICT, member.nickname() + "님은 지금 예매할 수 없어 좌석을 배정할 수 없어요.");
        }
    }

    private void requireNoOtherGroup(long memberId, long eventId) {
        if (groups.findActiveGroupId(memberId, eventId) != null) throw otherGroup();
    }

    /** 공통 규칙 4: 지금 보유 매수 + 그룹 자리 1매가 한도 안인지 */
    private void requireRoomForOne(long memberId, BookingTicketing ticketing) {
        int owned = holdingCount.ownedSeats(memberId, ticketing.eventId());
        if (owned + 1 > ticketing.maxPerMember()) {
            throw new BookingException(HttpStatus.CONFLICT,
                    "이 행사는 1인 " + ticketing.maxPerMember() + "매까지예요. 이미 " + owned + "매를 가지고 있어요.");
        }
    }

    /** 공통 규칙 6·7, AGENTS.md 7장: 판매 중인 선착순 지정석, 자기 행사가 아닐 것 */
    private void requireGroupSale(BookingTicketing ticketing, long memberId, LocalDateTime now) {
        requireOnSale(ticketing, now);
        if (groups.isLotteryEvent(ticketing.eventId())) {
            throw new BookingException(HttpStatus.CONFLICT, "추첨 회차는 그룹 예매를 쓸 수 없어요.");
        }
        if (ticketing.ownerMemberId() != null && ticketing.ownerMemberId() == memberId) {
            throw new BookingException(HttpStatus.FORBIDDEN, "자기 행사는 예매할 수 없어요.");
        }
    }

    static void requireOnSale(BookingTicketing ticketing, LocalDateTime now) {
        if (now.isBefore(ticketing.opensAt())) throw new BookingException(HttpStatus.CONFLICT, "아직 예매 오픈 전이에요.");
        if (!now.isBefore(ticketing.closesAt())) throw new BookingException(HttpStatus.CONFLICT, "판매가 종료됐어요.");
    }

    private BookingTicketing ticketingOf(long eventId) {
        Long ticketingId = groups.findTicketingIdByEvent(eventId);
        BookingTicketing ticketing = ticketingId == null ? null : booking.findBookingTicketing(ticketingId);
        if (ticketing == null) throw new BookingException(HttpStatus.NOT_FOUND, "예매할 수 없는 행사예요.");
        return ticketing;
    }

    private static BookingException otherGroup() {
        return new BookingException(HttpStatus.CONFLICT, "이미 이 행사의 다른 그룹 예매에 참여 중이에요.");
    }

    private static BookingException notFound() {
        return new BookingException(HttpStatus.NOT_FOUND, "그룹을 찾을 수 없어요.");
    }
}
