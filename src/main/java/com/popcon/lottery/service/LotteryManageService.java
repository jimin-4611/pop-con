package com.popcon.lottery.service;

import com.popcon.common.constant.Policy;
import com.popcon.common.dto.PageRequest;
import com.popcon.common.dto.PageResponse;
import com.popcon.lottery.dto.LotteryDtos.LotteryForm;
import com.popcon.lottery.dto.LotteryDtos.ManagedTicketing;
import com.popcon.lottery.mapper.LotteryMapper;
import com.popcon.lottery.mapper.LotteryMapper.LotteryRow;
import com.popcon.lottery.mapper.LotteryMapper.ManageRow;
import com.popcon.lottery.mapper.LotteryMapper.NewLottery;
import com.popcon.notification.domain.NotificationType;
import com.popcon.notification.service.EventLabel;
import com.popcon.notification.service.NotificationService;
import com.popcon.ticketing.service.BookingException;
import com.popcon.waitlist.service.WaitlistLinks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * [L-01] 관계자·관리자가 티켓팅을 추첨 판매로 설정한다 (응모 기간, 추첨 시각, 1인 응모 매수).
 * 관계자는 자기 행사만 (소유자 검증은 여기서 한다, AGENTS.md 7장). 관리자는 모든 행사.
 * <ul>
 *   <li>이미 판매·선점된 좌석이 있으면 추첨으로 바꿀 수 없다 (좌석은 추첨으로만 배정)</li>
 *   <li>응모가 들어온 뒤에는 일정을 바꿀 수 없고, 추첨 전이면 취소할 수 있다 (응모도 함께 취소, 알림)</li>
 *   <li>추첨이 끝난(DRAWN·COMPLETED) 추첨은 바꾸거나 취소할 수 없다</li>
 * </ul>
 */
@Service
@Profile("cluster")
public class LotteryManageService {
    private static final Logger log = LoggerFactory.getLogger(LotteryManageService.class);
    private static final Set<String> CLOSED_EVENT = Set.of("ENDED", "REJECTED", "SUSPENDED", "HIDDEN");

    private final LotteryMapper mapper;
    private final NotificationService notifications;

    public LotteryManageService(LotteryMapper mapper, NotificationService notifications) {
        this.mapper = mapper;
        this.notifications = notifications;
    }

    /** @param ownerMemberId 관계자 ID. 관리자는 null (전체) */
    public PageResponse<ManagedTicketing> list(Long ownerMemberId, PageRequest page) {
        LocalDateTime now = now();
        long total = mapper.countManageRows(ownerMemberId);
        List<ManagedTicketing> rows = mapper.findManageRows(ownerMemberId, page.getOffset(), page.getSize()).stream()
                .map(row -> toView(row, now)).toList();
        return new PageResponse<>(rows, total, page);
    }

    /** 추첨 설정 저장 (없으면 만들고, 응모 전이면 고친다). actorId는 관계자 ID, 관리자면 null */
    @Transactional
    public ManagedTicketing save(Long actorId, long ticketingId, LotteryForm form) {
        ManageRow row = requireManageable(actorId, ticketingId);
        LocalDateTime now = now();
        String invalid = LotteryRules.validate(form, now, row.showStartsAt(), row.maxPerMember());
        if (invalid != null) throw new BookingException(HttpStatus.BAD_REQUEST, invalid);
        int maxQty = form.maxQty() == null ? Policy.LOTTERY_MAX_QTY : form.maxQty();

        LotteryRow existing = mapper.findByEvent(row.eventId());
        if (existing == null) {
            // TODO(확인 필요): 좌석 상태 확인과 저장 사이에 선점이 들어오는 경우. 오픈 전 설정을 전제로 한다
            requireConvertible(row);
            try {
                mapper.insertLottery(new NewLottery(row.eventId(), form.entryOpensAt(), form.entryClosesAt(),
                        form.drawAt(), maxQty));
            } catch (DuplicateKeyException e) {
                throw new BookingException(HttpStatus.CONFLICT, "이미 추첨 설정이 있어요. 새로고침해 주세요.");
            }
        } else {
            LotteryRow lottery = mapper.lockLottery(existing.lotteryId());
            if ("DRAWN".equals(lottery.status()) || "COMPLETED".equals(lottery.status())) {
                throw new BookingException(HttpStatus.CONFLICT, "이미 추첨한 행사라 바꿀 수 없어요.");
            }
            if (mapper.countEntries(lottery.lotteryId()) > 0) {
                throw new BookingException(HttpStatus.CONFLICT, "응모가 들어와 일정을 바꿀 수 없어요. 추첨을 취소한 뒤 다시 설정해 주세요.");
            }
            if ("CANCELLED".equals(lottery.status())) requireConvertible(row);
            mapper.updateSchedule(lottery.lotteryId(), form.entryOpensAt(), form.entryClosesAt(), form.drawAt(), maxQty);
        }
        log.info("[L-01] 추첨 설정 저장 ticketingId={} actor={} form={}", ticketingId, actorId, form);
        return toView(mapper.findManageRow(ticketingId), now);
    }

    /** 추첨 전이면 취소. 응모도 취소하고 응모자에게 알린다 */
    @Transactional
    public ManagedTicketing cancel(Long actorId, long ticketingId) {
        ManageRow row = requireManageable(actorId, ticketingId);
        LotteryRow existing = mapper.findByEvent(row.eventId());
        if (existing == null) throw new BookingException(HttpStatus.NOT_FOUND, "추첨 설정이 없어요.");
        LotteryRow lottery = mapper.lockLottery(existing.lotteryId());
        if ("CANCELLED".equals(lottery.status())) return toView(row, now());
        if (mapper.cancelLottery(lottery.lotteryId()) == 0) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 추첨한 행사라 취소할 수 없어요.");
        }
        List<Long> entrants = mapper.findAppliedMemberIds(lottery.lotteryId());
        mapper.cancelAppliedEntries(lottery.lotteryId());
        for (long memberId : entrants) {
            notifications.notifyAfterCommit(memberId, NotificationType.LOTTERY_RESULT, "추첨이 취소됐어요",
                    EventLabel.withRound(row.title(), row.roundNo()) + " 추첨 판매가 취소돼 응모가 함께 취소됐어요.", WaitlistLinks.ticketing(ticketingId));
        }
        log.info("[L-01] 추첨 취소 ticketingId={} actor={} entrants={}", ticketingId, actorId, entrants.size());
        return toView(mapper.findManageRow(ticketingId), now());
    }

    private ManageRow requireManageable(Long actorId, long ticketingId) {
        ManageRow row = mapper.findManageRow(ticketingId);
        // 관계자에게는 남의 행사가 있는지도 알려 주지 않는다
        if (row == null || (actorId != null && !Objects.equals(row.ownerMemberId(), actorId))) {
            throw new BookingException(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요.");
        }
        if (CLOSED_EVENT.contains(row.eventStatus())) {
            throw new BookingException(HttpStatus.CONFLICT, "종료되었거나 공개되지 않는 행사예요.");
        }
        return row;
    }

    /** 추첨 판매로 바꿀 수 있는지: 팔리거나 잡힌 좌석이 없고, 공통 규칙 6에 따라 진행 중인 그룹 예매도 없어야 한다 */
    private void requireConvertible(ManageRow row) {
        if (mapper.countNonAvailableSeats(layoutOf(row)) > 0) {
            throw new BookingException(HttpStatus.CONFLICT, "이미 예매·선점된 좌석이 있어 추첨 판매로 바꿀 수 없어요.");
        }
        if (mapper.countActiveGroupBookings(row.eventId()) > 0) {
            throw new BookingException(HttpStatus.CONFLICT, "진행 중인 그룹 예매가 있어 추첨 판매로 바꿀 수 없어요.");
        }
    }

    private long layoutOf(ManageRow row) {
        Long layoutId = mapper.findLayoutId(row.ticketingId());
        if (layoutId == null) throw new BookingException(HttpStatus.CONFLICT, "좌석 배치도가 없는 행사예요.");
        return layoutId;
    }

    private static ManagedTicketing toView(ManageRow row, LocalDateTime now) {
        String phase = row.lotteryId() == null ? null
                : LotteryRules.phase(row.lotteryStatus(), row.entryOpensAt(), row.entryClosesAt(), now);
        boolean editable = !CLOSED_EVENT.contains(row.eventStatus())
                && (phase == null || "CANCELLED".equals(phase) || (row.entryCount() == 0
                && !"DRAWN".equals(phase) && !"COMPLETED".equals(phase)));
        return new ManagedTicketing(row.ticketingId(), row.eventId(), row.title(), row.eventStatus(), row.opensAt(),
                row.closesAt(), row.showStartsAt(), row.maxPerMember(), row.lotteryId(), row.entryOpensAt(),
                row.entryClosesAt(), row.drawAt(), row.maxQty(), phase, row.entryCount(), editable, row.roundNo());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(Policy.ZONE);
    }
}
