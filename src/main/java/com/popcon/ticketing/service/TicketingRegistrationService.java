package com.popcon.ticketing.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.popcon.common.constant.Policy;
import com.popcon.search.service.EventIndexChangedEvent;
import com.popcon.event.service.AddressRegionResolver;
import com.popcon.event.service.AddressRegionResolver.RegionCodes;
import com.popcon.event.service.EventExtrasWriter;
import com.popcon.event.service.RegistrationDates;
import com.popcon.ticketing.domain.RegistrationEvent;
import com.popcon.ticketing.domain.RegistrationLayout;
import com.popcon.ticketing.domain.RegistrationVenue;
import com.popcon.ticketing.dto.TicketingEditDtos.CurrentLayout;
import com.popcon.ticketing.dto.TicketingEditDtos.EditView;
import com.popcon.ticketing.dto.TicketingEditDtos.RoundView;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateRequest;
import com.popcon.ticketing.dto.TicketingEditDtos.UpdateResult;
import com.popcon.ticketing.dto.TicketingRegistrationRequest;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Facility;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Round;
import com.popcon.ticketing.dto.TicketingRegistrationRequest.Seat;
import com.popcon.ticketing.mapper.TicketingEditMapper;
import com.popcon.ticketing.mapper.TicketingEditMapper.EditTarget;
import com.popcon.ticketing.mapper.TicketingEditMapper.EventChange;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewLayout;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewRoundEvent;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewTicketing;
import com.popcon.ticketing.mapper.TicketingEditMapper.NewVenue;
import com.popcon.ticketing.mapper.TicketingEditMapper.RoundRow;
import com.popcon.ticketing.repository.TicketingRegistrationRepository;
import com.popcon.upload.domain.ImageUrls;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * [P/T] 지정석 티켓팅을 승인 대기로 등록하고, [P-03] 판매 전이면 주최사가 고쳐 다시 심사받게 한다.
 * [P][T] 회차가 여럿이면 1회차가 대표 행사이고, 2회차부터는 대표를 복사한 숨은 행사·티켓팅·배치도를 회차마다 둔다.
 * 선점·매수 제한·대기열·추첨은 그 회차 행사(event_id)로 동작한다.
 */
@Service
public class TicketingRegistrationService {
    /** [P-03] 주최사가 고칠 수 있는 행사 상태. 고치면 PENDING으로 돌아가 관리자가 다시 승인한다 */
    static final List<String> EDITABLE_STATUSES = List.of("PENDING", "REJECTED", "APPROVED");

    /** 좌석·시설 INSERT 한 문장에 넣는 행 수 */
    static final int INSERT_CHUNK = 1000;

    // MySQL JSON은 100단계보다 깊으면 저장을 거절하므로 그보다 얕게 끊는다
    private static final ObjectReader DRAFT_READER = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(64).build()).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build().reader();

    private final TicketingRegistrationRepository repository;
    private final TicketingEditMapper editMapper;
    private final ApplicationEventPublisher events;
    /** [P][C-05][C-10] 행사 공지·태그·회차 출연진 */
    private final EventExtrasWriter extras;
    /** [P][C] 주소 → 장소 시·도/시·군·구 코드 (지역 필터) */
    private final AddressRegionResolver regions;
    private final Clock clock;

    @Autowired
    public TicketingRegistrationService(TicketingRegistrationRepository repository, TicketingEditMapper editMapper,
                                        ApplicationEventPublisher events, EventExtrasWriter extras,
                                        AddressRegionResolver regions) {
        this(repository, editMapper, events, extras, regions, Clock.system(Policy.ZONE));
    }

    TicketingRegistrationService(TicketingRegistrationRepository repository, TicketingEditMapper editMapper,
                                 ApplicationEventPublisher events, EventExtrasWriter extras,
                                 AddressRegionResolver regions, Clock clock) {
        this.repository = repository;
        this.editMapper = editMapper;
        this.events = events;
        this.extras = extras;
        this.regions = regions;
        this.clock = clock;
    }

    /** eventId·ticketingId: 대표(1회차) */
    public record RegistrationResult(long eventId, long ticketingId, int roundCount) {}

    /** [P][T] 검증·정렬한 회차 (분 단위) */
    record PlannedRound(LocalDate date, LocalDateTime startsAt, LocalDateTime endsAt) {}

    /** 승인된 주최사가 아니다. suspended면 정지된 관계자라서 막힌 것 (화면에 정지를 알린다) */
    public static class OrganizerRequired extends RuntimeException {
        private final boolean suspended;

        public OrganizerRequired() {
            this(false);
        }

        public OrganizerRequired(boolean suspended) {
            this.suspended = suspended;
        }

        public boolean suspended() {
            return suspended;
        }
    }

    /** [P-03] 수정을 받지 않는 이유. code는 화면이 "다시 불러오기"를 보여 줄지 가르는 데 쓴다 */
    public enum EditRejection {
        NOT_FOUND(HttpStatus.NOT_FOUND, "티켓팅을 찾을 수 없어요."),
        NOT_EDITABLE(HttpStatus.CONFLICT, "종료·숨김·판매 중지된 티켓팅은 수정할 수 없어요."),
        // TODO(확인 필요): 판매 흔적이 하나라도 있으면 수정을 막는다는 정책은 기능설계서에 없다. 팀 확인 후 확정
        SALES_STARTED(HttpStatus.CONFLICT, "예매·대기열·추첨 기록이 있는 티켓팅은 수정할 수 없어요."),
        VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 곳에서 먼저 수정했어요. 다시 불러와 주세요.");

        public final HttpStatus status;
        public final String message;

        EditRejection(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    public static class EditRejected extends RuntimeException {
        private final EditRejection rejection;

        public EditRejected(EditRejection rejection) {
            super(rejection.message);
            this.rejection = rejection;
        }

        public EditRejection rejection() {
            return rejection;
        }
    }

    /** 등록·수정이 같이 쓰는 검증 결과 */
    private record Prepared(String title, String normalizedTitle, String posterUrl, String editorDraft,
                            int minPrice, int maxPrice, List<PlannedRound> rounds,
                            String notice, List<String> tags, Map<Integer, String> casts) {}

    @Transactional
    public RegistrationResult register(long memberId, TicketingRegistrationRequest request) {
        requireOrganizer(memberId);
        Prepared prepared = prepare(request);
        requireSellable(request, prepared.rounds());

        String address = request.address().trim();
        RegionCodes region = regions.resolve(address);
        var venue = new RegistrationVenue(request.venue().trim(), address, memberId, region.sidoCode(),
                region.sigunguCode());
        var layout = new RegistrationLayout(memberId, request.venue().trim(), request.columns(), request.rows(),
                prepared.editorDraft());
        repository.save(venue);
        repository.save(layout);
        // 좌석은 최대 수천 개라 JPA로 한 건씩 넣지 않고(IDENTITY라 묶어 보내지 못함) MyBatis 여러 행 INSERT로 넣는다.
        // 같은 트랜잭션이므로 배치도 행을 먼저 DB로 내보낸다 (AGENTS.md 3장)
        repository.flush();
        insertLayoutItems(layout.id(), request);

        var event = new RegistrationEvent(prepared.title(), prepared.normalizedTitle(), request.category().name(),
                request.description().trim(), prepared.posterUrl(), request.startDate(), request.endDate(),
                prepared.minPrice(), prepared.maxPrice(), venue.id(), memberId, layout.id(), request.maxPerMember());
        repository.save(event);
        // 티켓팅은 회차마다 MyBatis로 넣고, 2회차부터는 대표 행사·배치도 행을 복사하므로 먼저 DB로 내보낸다 (AGENTS.md 3장)
        repository.flush();
        List<PlannedRound> rounds = prepared.rounds();
        PlannedRound first = rounds.get(0);
        var ticketing = new NewTicketing(event.id(), layout.id(), request.bookingOpensAt(),
                closesAt(request, first), request.maxPerMember(), first.startsAt(), first.endsAt());
        editMapper.insertTicketing(ticketing);
        editMapper.insertSchedule(event.id(), ticketing.ticketingId, 1, first.startsAt(), first.endsAt());
        for (int i = 1; i < rounds.size(); i++) {
            addRound(event.id(), layout.id(), i + 1, rounds.get(i), request);
        }
        extras.saveEventExtras(event.id(), prepared.notice(), prepared.tags());
        extras.saveCasts(event.id(), prepared.casts());
        // [T-18][P] 일반예매(false)면 대기실 없이 판다. 회차를 다 만든 뒤 묶음 전체에 적용한다
        if (Boolean.FALSE.equals(request.useWaitingRoom())) editMapper.setWaitingRoom(event.id(), false);
        return new RegistrationResult(event.id(), ticketing.ticketingId, rounds.size());
    }

    /**
     * [P] 새로 등록할 때는 처음부터 팔 수 없는 행사를 받지 않는다: 이미 끝난 기간, 지난 판매 종료, 이미 시작한 회차.
     * 수정은 이미 지난 1회차가 있어도 다른 내용을 고칠 수 있게 이 검사를 하지 않는다 (판매 흔적이 없을 때만 고칠 수 있다).
     */
    private void requireSellable(TicketingRegistrationRequest request, List<PlannedRound> rounds) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (request.endDate().isBefore(now.toLocalDate())) {
            throw new IllegalArgumentException("행사 종료일이 이미 지났어요. 행사 기간을 확인해 주세요.");
        }
        if (!request.bookingClosesAt().isAfter(now)) {
            throw new IllegalArgumentException("티켓 판매 종료 시각이 이미 지났어요.");
        }
        if (rounds.stream().anyMatch(round -> !round.startsAt().isAfter(now))) {
            throw new IllegalArgumentException("이미 시작한 회차는 등록할 수 없어요. 회차 날짜와 시각을 확인해 주세요.");
        }
    }

    /** [P][T] 대표 배치도(좌석·시설·편집기 상태·version)와 행사를 복사해 회차 하나를 만든다 */
    private void addRound(long headEventId, long headLayoutId, int roundNo, PlannedRound round,
                          TicketingRegistrationRequest request) {
        var layout = new NewLayout(headLayoutId);
        editMapper.cloneLayout(layout);
        editMapper.cloneSeats(headLayoutId, layout.layoutId);
        editMapper.cloneObjects(headLayoutId, layout.layoutId);
        var event = new NewRoundEvent(headEventId, layout.layoutId, round.date());
        editMapper.insertRoundEvent(event);
        var ticketing = new NewTicketing(event.eventId, layout.layoutId, request.bookingOpensAt(),
                closesAt(request, round), request.maxPerMember(), round.startsAt(), round.endsAt());
        editMapper.insertTicketing(ticketing);
        editMapper.insertSchedule(headEventId, ticketing.ticketingId, roundNo, round.startsAt(), round.endsAt());
    }

    /** [P][T] 회차를 지운다. 판매 흔적이 없을 때만 부른다. 회차 행은 먼저 지웠고, FK 순서대로 지운다 */
    private void dropRound(long headEventId, RoundRow round) {
        editMapper.deleteTicketing(round.ticketingId());
        editMapper.deleteEmptyCancelledLottery(round.eventId());
        editMapper.deleteRoundEvent(headEventId, round.eventId());
        editMapper.deleteSeats(round.layoutId());
        editMapper.deleteObjects(round.layoutId());
        editMapper.deleteLayout(round.layoutId());
    }

    /**
     * [P][T] 회차의 판매는 공통 판매 종료와 그 회차 시작 중 이른 때 끝난다.
     * TODO(확인 필요): 회차별 판매 종료 시각은 기능설계서에 없다. 팀 확인 후 확정
     */
    static LocalDateTime closesAt(TicketingRegistrationRequest request, PlannedRound round) {
        if (request.bookingClosesAt().isBefore(round.startsAt())) {
            return request.bookingClosesAt();
        }
        return round.startsAt();
    }

    /** [P-03] 수정 화면에 채울 값. 편집기 상태가 없는 예전 배치도는 editorDraft가 null이다 */
    @Transactional(readOnly = true)
    public EditView detail(long memberId, long ticketingId) {
        requireOrganizer(memberId);
        EditTarget target = ownedTarget(memberId, ticketingId);
        List<RoundRow> rounds = editMapper.findRounds(target.eventId());
        EditRejection block = editBlock(target.status(), hasGroupSaleTrace(target, rounds));
        List<Seat> seats = editMapper.findSeats(target.layoutId());
        List<Facility> facilities = editMapper.findFacilities(target.layoutId());
        Map<Integer, String> casts = extras.casts(target.eventId());
        return new EditView(target.ticketingId(), target.eventId(), target.status(), target.rejectReason(),
                target.title(), target.category(), target.description(), target.posterUrl(),
                target.venue(), target.address(), target.startDate(), target.endDate(),
                target.bookingOpensAt(), target.bookingClosesAt(), target.maxPerMember(),
                target.version(), target.editorDraft(),
                new CurrentLayout(target.gridColumns(), target.gridRows(), seats.size(), seats, facilities),
                block == null, block == null ? null : block.message,
                rounds.stream().map(r -> new RoundView(r.roundNo(), r.ticketingId(), r.startsAt().toLocalDate(),
                        r.startsAt().toLocalTime(), r.endsAt().toLocalTime(), casts.get(r.roundNo()))).toList(),
                extras.notice(target.eventId()), extras.tags(target.eventId()),
                !Boolean.FALSE.equals(editMapper.findWaitingRoom(target.ticketingId())));
    }

    /**
     * [P-03] 내 행사 목록의 "수정"/"보기" 구분. 수정 화면(detail)의 editable과 같은 판단이다.
     * 목록 SQL이 소유자 범위로 고른 티켓팅만 넘긴다.
     */
    @Transactional(readOnly = true)
    public boolean isEditable(long ticketingId) {
        EditTarget target = editMapper.findTarget(ticketingId);
        if (target == null) return false;
        return editBlock(target.status(), hasGroupSaleTrace(target, editMapper.findRounds(target.eventId()))) == null;
    }

    /** [P][T] 회차 묶음의 판매 흔적. 한 회차라도 흔적이 있으면 묶음 전체를 고칠 수 없다 */
    private boolean hasGroupSaleTrace(EditTarget head, List<RoundRow> rounds) {
        if (editMapper.hasSaleTrace(head.eventId(), head.layoutId())) return true;
        return laterRounds(head, rounds).stream().anyMatch(r -> editMapper.hasSaleTrace(r.eventId(), r.layoutId()));
    }

    /** 2회차부터 (회차 번호 순) */
    private static List<RoundRow> laterRounds(EditTarget head, List<RoundRow> rounds) {
        return rounds.stream().filter(r -> r.ticketingId() != head.ticketingId()).toList();
    }

    /**
     * [P-03] 행사·장소·티켓팅·배치도를 한 트랜잭션에서 고친다. 배치도 version을 먼저 올려(4장 ③) 동시 수정을 막고,
     * 좌석을 잠근 뒤 판매 흔적이 없을 때만 좌석·시설을 통째로 바꾼다.
     * [P][T] 회차 행사는 대표 배치도 version이 묶음의 잠금이다. 모든 회차 좌석을 배치도 ID 오름차순으로 잠그고,
     * 묶음 어디에도 판매 흔적이 없을 때만 회차를 고치고 더하고 지운다. 2회차부터는 대표를 다시 복사한다.
     * TODO(확인 필요): 판매 흔적이 생긴 뒤 회차를 더하거나 지우는 기능은 없다 (지금은 묶음 전체 수정을 막는다)
     */
    @Transactional
    public UpdateResult update(long memberId, long ticketingId, UpdateRequest update) {
        requireOrganizer(memberId);
        TicketingRegistrationRequest request = update.ticketing();
        Prepared prepared = prepare(request);
        EditTarget target = ownedTarget(memberId, ticketingId);
        reject(editBlock(target.status(), false));
        List<RoundRow> rounds = editMapper.findRounds(target.eventId());
        List<RoundRow> current = laterRounds(target, rounds);
        List<PlannedRound> planned = prepared.rounds();

        String venueName = request.venue().trim();
        if (editMapper.bumpLayout(target.layoutId(), update.version(), venueName, request.columns(), request.rows(),
                prepared.editorDraft()) != 1) {
            throw new EditRejected(EditRejection.VERSION_CONFLICT);
        }
        for (RoundRow round : current) {
            editMapper.copyLayoutFrom(target.layoutId(), round.layoutId());
        }
        List<Long> layoutIds = new ArrayList<>(List.of(target.layoutId()));
        current.forEach(round -> layoutIds.add(round.layoutId()));
        // 판매 흔적 조회는 트랜잭션 첫 읽기 시점의 스냅샷(REPEATABLE READ)이라, 잠그는 사이 커밋된 선점은
        // 잠금 읽기로 받은 좌석 상태로만 보인다. 좌석 목록은 배치도 version을 올린 뒤라 이 수정 말고는 바뀌지 않는다
        boolean seatInUse = false;
        for (long layoutId : layoutIds.stream().sorted().toList()) {
            List<Long> seatIds = editMapper.findSeatIds(layoutId);
            if (seatIds.isEmpty()) continue;
            seatInUse |= editMapper.lockSeats(seatIds).stream().anyMatch(status -> !"AVAILABLE".equals(status));
        }
        if (seatInUse || hasGroupSaleTrace(target, current)) {
            throw new EditRejected(EditRejection.SALES_STARTED);
        }

        long venueId = saveVenue(memberId, target.venueId(), venueName, request.address().trim());
        var change = new EventChange(prepared.title(), prepared.normalizedTitle(), request.category().name(),
                request.description().trim(), prepared.posterUrl(), posterSource(prepared.posterUrl()),
                request.startDate(), request.endDate(), prepared.minPrice(), prepared.maxPrice(),
                request.maxPerMember(), venueId);
        if (editMapper.updateEvent(target.eventId(), memberId, change, EDITABLE_STATUSES) != 1) {
            throw new EditRejected(EditRejection.NOT_EDITABLE);
        }
        editMapper.deleteSeats(target.layoutId());
        editMapper.deleteObjects(target.layoutId());
        insertLayoutItems(target.layoutId(), request);

        updateRounds(target, current, planned, request);
        extras.saveEventExtras(target.eventId(), prepared.notice(), prepared.tags());
        extras.saveCasts(target.eventId(), prepared.casts());
        // [T-18][P] 값이 오면 바꾸고(새로 만든 회차 포함), 없으면 그대로 둔다. 새 회차는 DB 기본값(대기실 사용)으로 들어가므로 다시 맞춘다
        Boolean waitingRoom = request.useWaitingRoom() != null ? request.useWaitingRoom()
                : editMapper.findWaitingRoom(target.ticketingId());
        if (waitingRoom != null) editMapper.setWaitingRoom(target.eventId(), waitingRoom);
        events.publishEvent(new EventIndexChangedEvent(target.eventId())); // [S] 커밋 후 다시 색인 (PENDING이면 검색에서 빠진다)
        return new UpdateResult(target.eventId(), target.ticketingId(), update.version() + 1, "PENDING");
    }

    /**
     * [P][T] 회차 행을 새로 쓴다. 판매 흔적이 없으므로 시작 순서대로 기존 회차를 다시 쓰고, 모자라면 만들고, 남으면 지운다.
     * 1회차는 항상 대표 행사다.
     * TODO(확인 필요): 대표(1회차) 회차만 취소하는 기능은 없다. 추첨은 지금처럼 회차(티켓팅)마다 따로 설정한다
     */
    private void updateRounds(EditTarget head, List<RoundRow> current, List<PlannedRound> planned,
                              TicketingRegistrationRequest request) {
        editMapper.deleteSchedules(head.eventId());
        for (int i = 0; i < planned.size(); i++) {
            PlannedRound round = planned.get(i);
            if (i == 0) {
                setRoundTicketing(head.ticketingId(), round, request);
                editMapper.insertSchedule(head.eventId(), head.ticketingId(), 1, round.startsAt(), round.endsAt());
            } else if (i <= current.size()) {
                RoundRow existing = current.get(i - 1);
                editMapper.copyRoundEvent(head.eventId(), existing.eventId(), round.date());
                setRoundTicketing(existing.ticketingId(), round, request);
                editMapper.deleteSeats(existing.layoutId());
                editMapper.deleteObjects(existing.layoutId());
                editMapper.cloneSeats(head.layoutId(), existing.layoutId());
                editMapper.cloneObjects(head.layoutId(), existing.layoutId());
                editMapper.insertSchedule(head.eventId(), existing.ticketingId(), i + 1, round.startsAt(),
                        round.endsAt());
            } else {
                addRound(head.eventId(), head.layoutId(), i + 1, round, request);
            }
        }
        for (int i = planned.size() - 1; i < current.size(); i++) {
            dropRound(head.eventId(), current.get(i));
        }
    }

    private void setRoundTicketing(long ticketingId, PlannedRound round, TicketingRegistrationRequest request) {
        editMapper.updateRoundTicketing(ticketingId, request.bookingOpensAt(), closesAt(request, round),
                request.maxPerMember(), round.startsAt(), round.endsAt());
    }

    /** 좌석·시설을 여러 행 INSERT로 넣는다. 한 문장이 너무 커지지 않게 INSERT_CHUNK 행씩 나눈다 */
    private void insertLayoutItems(long layoutId, TicketingRegistrationRequest request) {
        List<Seat> seats = request.seats().stream()
                .map(seat -> new Seat(seat.name().trim(), seat.x(), seat.y(), seat.price())).toList();
        for (int from = 0; from < seats.size(); from += INSERT_CHUNK) {
            editMapper.insertSeats(layoutId, seats.subList(from, Math.min(from + INSERT_CHUNK, seats.size())));
        }
        List<Facility> facilities = request.facilities().stream()
                .map(f -> new Facility(f.name().trim(), f.type(), f.x(), f.y(), f.width(), f.height())).toList();
        for (int from = 0; from < facilities.size(); from += INSERT_CHUNK) {
            editMapper.insertObjects(layoutId, facilities.subList(from, Math.min(from + INSERT_CHUNK, facilities.size())));
        }
    }

    /** [P-03] 수정을 막는 이유. null이면 고칠 수 있다 */
    static EditRejection editBlock(String status, boolean hasSaleTrace) {
        if (!EDITABLE_STATUSES.contains(status)) return EditRejection.NOT_EDITABLE;
        return hasSaleTrace ? EditRejection.SALES_STARTED : null;
    }

    private static void reject(EditRejection rejection) {
        if (rejection != null) throw new EditRejected(rejection);
    }

    private void requireOrganizer(long memberId) {
        if (!repository.isActiveOrganizer(memberId)) {
            throw new OrganizerRequired(repository.isSuspended(memberId));
        }
    }

    /** 다른 주최사의 티켓팅은 있는지도 알려 주지 않는다 */
    private EditTarget ownedTarget(long memberId, long ticketingId) {
        EditTarget target = editMapper.findTarget(ticketingId);
        if (target == null || !Objects.equals(target.ownerMemberId(), memberId)) {
            throw new EditRejected(EditRejection.NOT_FOUND);
        }
        return target;
    }

    /** 등록 때 만든 자기 장소는 고치고, 다른 행사와 같이 쓰는 장소면 새로 만든다 */
    private long saveVenue(long memberId, Long venueId, String name, String address) {
        RegionCodes region = regions.resolve(address);
        if (venueId != null && editMapper.updateVenue(venueId, memberId, name, address,
                region.sidoCode(), region.sigunguCode()) == 1) {
            return venueId;
        }
        var venue = new NewVenue(name, address, memberId, region.sidoCode(), region.sigunguCode());
        editMapper.insertVenue(venue);
        return venue.venueId;
    }

    private Prepared prepare(TicketingRegistrationRequest request) {
        String poster = validate(request);
        String title = request.title().trim();
        String normalized = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        if (normalized.isEmpty() || normalized.length() > 200) {
            throw new IllegalArgumentException("행사명에 글자나 숫자를 입력해 주세요.");
        }
        var prices = request.seats().stream().mapToInt(Seat::price).summaryStatistics();
        List<PlannedRound> rounds = validRounds(request);
        return new Prepared(title, normalized, poster, editorDraft(request.editorDraft()),
                prices.getMin(), prices.getMax(), rounds, EventExtrasWriter.validNotice(request.notice()),
                EventExtrasWriter.validTags(request.tags()), castsByRoundNo(request, rounds));
    }

    private static final String ROUNDS_REQUIRED = "공연 회차를 1개 이상 추가하세요.";

    /**
     * [P][T] 회차: 행사 기간 안, 시작 &lt; 종료, 같은 날 같은 시작 시각 중복 없음, 티켓 오픈보다 늦게 시작.
     * 시작 순으로 정렬해 회차 번호를 매긴다. 회차가 없으면(null 포함) 받지 않는다.
     */
    static List<PlannedRound> validRounds(TicketingRegistrationRequest request) {
        if (request.rounds() == null || request.rounds().isEmpty()) throw new IllegalArgumentException(ROUNDS_REQUIRED);
        if (request.rounds().size() > Policy.SEAT_MAX_ROUNDS) {
            throw new IllegalArgumentException("회차는 " + Policy.SEAT_MAX_ROUNDS + "개까지 등록할 수 있어요.");
        }
        Set<LocalDateTime> starts = new HashSet<>();
        List<PlannedRound> rounds = new ArrayList<>();
        for (Round round : request.rounds()) {
            if (round.date().isBefore(request.startDate()) || round.date().isAfter(request.endDate())) {
                throw new IllegalArgumentException("회차 날짜는 행사 기간 안에서 선택하세요.");
            }
            LocalDateTime startsAt = LocalDateTime.of(round.date(), round.startsAt().withSecond(0).withNano(0));
            LocalDateTime endsAt = LocalDateTime.of(round.date(), round.endsAt().withSecond(0).withNano(0));
            if (!startsAt.isBefore(endsAt)) {
                throw new IllegalArgumentException("회차의 종료 시각은 시작보다 늦어야 해요.");
            }
            if (!starts.add(startsAt)) {
                throw new IllegalArgumentException("같은 날짜·시작 시각의 회차가 겹쳐요.");
            }
            if (!request.bookingOpensAt().isBefore(startsAt)) {
                throw new IllegalArgumentException("티켓 오픈 시각은 모든 회차 시작보다 빨라야 해요.");
            }
            rounds.add(new PlannedRound(round.date(), startsAt, endsAt));
        }
        rounds.sort(Comparator.comparing(PlannedRound::startsAt));
        return List.copyOf(rounds);
    }

    /** [P] 회차 출연진을 정렬된 회차 번호(1부터)에 맞춘다. 출연진이 없는 회차는 빠진다 */
    static Map<Integer, String> castsByRoundNo(TicketingRegistrationRequest request, List<PlannedRound> rounds) {
        if (request.rounds() == null) return Map.of();
        Map<LocalDateTime, String> byStart = new HashMap<>();
        for (Round round : request.rounds()) {
            String cast = EventExtrasWriter.validCast(round.cast());
            if (cast != null) {
                byStart.put(LocalDateTime.of(round.date(), round.startsAt().withSecond(0).withNano(0)), cast);
            }
        }
        Map<Integer, String> casts = new HashMap<>();
        for (int i = 0; i < rounds.size(); i++) {
            String cast = byStart.get(rounds.get(i).startsAt());
            if (cast != null) casts.put(i + 1, cast);
        }
        return casts;
    }

    private static String posterSource(String posterUrl) {
        return ImageUrls.posterSource(posterUrl);
    }

    /** [P-03] 편집기 상태는 JSON 객체 글자 그대로 저장만 한다. 좌석은 요청의 seats·facilities가 기준이다 */
    private static String editorDraft(String draft) {
        if (draft == null) return null;
        if (draft.getBytes(StandardCharsets.UTF_8).length > Policy.SEAT_MAP_EDITOR_DRAFT_MAX_BYTES) {
            throw new IllegalArgumentException("좌석 배치 편집 정보가 너무 커요. 구역이나 시설 수를 줄여 주세요.");
        }
        try {
            if (DRAFT_READER.readTree(draft).isObject()) return draft;
        } catch (IOException ignored) {
            // 아래에서 같은 안내로 거절한다
        }
        throw new IllegalArgumentException("좌석 배치 편집 정보를 읽지 못했어요. 배치를 다시 적용해 주세요.");
    }

    private String validate(TicketingRegistrationRequest request) {
        RegistrationDates.requireInRange(LocalDate.now(clock), request.startDate(), request.endDate(),
                request.bookingOpensAt().toLocalDate(), request.bookingClosesAt().toLocalDate());
        if (request.endDate().isBefore(request.startDate())) {
            throw new IllegalArgumentException("행사 종료일은 시작일보다 빠를 수 없어요.");
        }
        if (!request.bookingOpensAt().isBefore(request.bookingClosesAt())) {
            throw new IllegalArgumentException("티켓 판매 종료는 오픈보다 늦어야 해요.");
        }
        boolean[][] occupied = new boolean[request.rows()][request.columns()];
        Set<String> names = new HashSet<>();
        for (var seat : request.seats()) {
            if (!names.add(seat.name().trim().toUpperCase(Locale.ROOT))) {
                throw new IllegalArgumentException("좌석 이름은 배치도 안에서 중복될 수 없어요.");
            }
            occupy(occupied, seat.x(), seat.y(), 1, 1);
        }
        for (var facility : request.facilities()) {
            occupy(occupied, facility.x(), facility.y(), facility.width(), facility.height());
        }
        String poster = request.posterUrl();
        if (poster == null || poster.isBlank()) {
            return null;
        }
        poster = poster.trim();
        if (!ImageUrls.isAllowed(poster)) {
            throw new IllegalArgumentException("포스터는 http 또는 https 주소를 입력하거나 이미지 파일을 올려 주세요.");
        }
        return poster;
    }

    private void occupy(boolean[][] occupied, int x, int y, int width, int height) {
        int right = x + width - 1;
        int bottom = y + height - 1;
        if (right > occupied[0].length || bottom > occupied.length) {
            throw new IllegalArgumentException("배치도 밖에 놓인 좌석 또는 시설물이 있어요.");
        }
        for (int row = y - 1; row < bottom; row++) {
            for (int col = x - 1; col < right; col++) {
                if (occupied[row][col]) {
                    throw new IllegalArgumentException("좌석 또는 시설물 위치가 겹쳐요.");
                }
                occupied[row][col] = true;
            }
        }
    }
}
