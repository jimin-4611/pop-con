package com.popcon.entry.service;

import com.popcon.common.constant.Policy;
import com.popcon.entry.dto.EntryInserts.NewEntryEvent;
import com.popcon.entry.dto.EntryInserts.NewSchedule;
import com.popcon.entry.dto.EntryInserts.NewVenue;
import com.popcon.entry.dto.EntryRegistrationRequest;
import com.popcon.entry.dto.EntryRegistrationRequest.Slot;
import com.popcon.entry.mapper.EntryRegistrationMapper;
import com.popcon.event.domain.Category;
import com.popcon.event.service.AddressRegionResolver;
import com.popcon.event.service.AddressRegionResolver.RegionCodes;
import com.popcon.event.service.EventExtrasWriter;
import com.popcon.event.service.RegistrationDates;
import com.popcon.upload.domain.ImageUrls;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
import java.util.Set;

/**
 * [P] 일반예매(입장권) 행사 등록. 지정석 티켓팅 등록(TicketingRegistrationService)과 같이 승인 대기(PENDING)로 넣고,
 * 관리자 승인(EntryReviewService) 뒤에 공개된다.
 * 방문 시간대 하나 = 회차(event_schedule) + 권종(entry_ticket_type, 이름 "일반", 정원 = 판매 수량).
 * TODO(확인 필요): 권종 여러 개(얼리버드·주말 등), 회차 없는 기간권, 등록 후 수정 화면은 아직 없다.
 */
@Service
public class EntryRegistrationService {

    static final String DEFAULT_TYPE_NAME = "일반";

    public record Result(long eventId, int scheduleCount) {
    }

    private final EntryRegistrationMapper mapper;

    /** [P][C-05][C-10] 행사 공지·태그·회차 출연진 */
    private final EventExtrasWriter extras;
    /** [P][C] 주소 → 장소 시·도/시·군·구 코드 (지역 필터) */
    private final AddressRegionResolver regions;
    private final Clock clock;

    @Autowired
    public EntryRegistrationService(EntryRegistrationMapper mapper, EventExtrasWriter extras,
                                    AddressRegionResolver regions) {
        this(mapper, extras, regions, Clock.system(Policy.ZONE));
    }

    EntryRegistrationService(EntryRegistrationMapper mapper, EventExtrasWriter extras,
                             AddressRegionResolver regions, Clock clock) {
        this.mapper = mapper;
        this.extras = extras;
        this.regions = regions;
        this.clock = clock;
    }

    @Transactional
    public Result register(long memberId, EntryRegistrationRequest request) {
        if (!mapper.isActiveOrganizer(memberId)) {
            throw new EntryException(HttpStatus.FORBIDDEN, mapper.isSuspended(memberId)
                    ? PartnerEventService.SUSPENDED_MESSAGE : "승인된 행사 주최사만 행사를 등록할 수 있어요.");
        }
        // 지정석 등록(TicketingRegistrationRequest.Category)과 같이 대문자 코드만 받는다
        Category category = Category.fromParam(request.category());
        if (category == null || !category.name().equals(request.category())) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "카테고리를 골라 주세요.");
        }
        String title = request.title().trim();
        String normalized = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        if (normalized.isEmpty() || normalized.length() > 200) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "행사명에 글자나 숫자를 입력해 주세요.");
        }
        try {
            RegistrationDates.requireInRange(LocalDate.now(clock), request.startDate(), request.endDate(),
                    request.bookingOpensAt().toLocalDate(), request.bookingClosesAt().toLocalDate());
        } catch (IllegalArgumentException e) {
            throw new EntryException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
        if (request.endDate().isBefore(request.startDate())) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "행사 종료일은 시작일보다 빠를 수 없어요.");
        }
        if (!request.bookingOpensAt().isBefore(request.bookingClosesAt())) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "예약 접수 종료는 시작보다 늦어야 해요.");
        }
        List<Slot> slots = validSlots(request);
        requireSellable(request, slots);
        String poster = validPoster(request.posterUrl());
        String notice;
        List<String> tags;
        List<String> casts = new ArrayList<>();
        try {
            notice = EventExtrasWriter.validNotice(request.notice());
            tags = EventExtrasWriter.validTags(request.tags());
            for (Slot slot : slots) casts.add(EventExtrasWriter.validCast(slot.cast()));
        } catch (IllegalArgumentException e) {
            throw new EntryException(HttpStatus.BAD_REQUEST, e.getMessage());
        }

        String address = request.address().trim();
        RegionCodes region = regions.resolve(address);
        NewVenue venue = new NewVenue(request.venue().trim(), address, memberId, region.sidoCode(),
                region.sigunguCode());
        mapper.insertVenue(venue);
        NewEntryEvent event = new NewEntryEvent(title, normalized, category.name(), request.description().trim(),
                poster, request.startDate(), request.endDate(), request.price(), venue.getVenueId(), memberId,
                request.maxPerMember(), request.bookingOpensAt().withSecond(0).withNano(0),
                request.bookingClosesAt().withSecond(0).withNano(0));
        mapper.insertEvent(event);

        int round = 1;
        for (Slot slot : slots) {
            NewSchedule schedule = new NewSchedule(event.getEventId(), round,
                    LocalDateTime.of(slot.date(), slot.startsAt().withSecond(0).withNano(0)),
                    LocalDateTime.of(slot.date(), slot.endsAt().withSecond(0).withNano(0)));
            mapper.insertSchedule(schedule);
            mapper.insertTicketType(event.getEventId(), schedule.getScheduleId(), DEFAULT_TYPE_NAME,
                    request.price(), slot.capacity(), request.maxPerMember(), 0);
            round++;
        }
        extras.saveEventExtras(event.getEventId(), notice, tags);
        Map<Integer, String> castByRound = new HashMap<>();
        for (int i = 0; i < casts.size(); i++) {
            if (casts.get(i) != null) castByRound.put(i + 1, casts.get(i));
        }
        extras.saveCasts(event.getEventId(), castByRound);
        // 승인 전(PENDING)이라 검색 색인 대상이 아니다. 승인할 때 색인한다 (EntryReviewService)
        return new Result(event.getEventId(), slots.size());
    }

    /** 행사 기간 안, 시작 &lt; 종료, 같은 날 같은 시작 시각 중복 없음. 날짜·시각 순으로 정렬해 회차 번호를 매긴다 */
    static List<Slot> validSlots(EntryRegistrationRequest request) {
        if (request.slots().size() > Policy.ENTRY_MAX_SCHEDULES) {
            throw new EntryException(HttpStatus.BAD_REQUEST,
                    "방문 시간대는 " + Policy.ENTRY_MAX_SCHEDULES + "개까지 등록할 수 있어요.");
        }
        Set<LocalDateTime> starts = new HashSet<>();
        for (Slot slot : request.slots()) {
            if (slot.date().isBefore(request.startDate()) || slot.date().isAfter(request.endDate())) {
                throw new EntryException(HttpStatus.BAD_REQUEST, "방문 날짜는 행사 기간 안에서 선택하세요.");
            }
            if (!slot.startsAt().isBefore(slot.endsAt())) {
                throw new EntryException(HttpStatus.BAD_REQUEST, "방문 시간대의 종료 시각은 시작보다 늦어야 해요.");
            }
            if (!starts.add(LocalDateTime.of(slot.date(), slot.startsAt().withSecond(0).withNano(0)))) {
                throw new EntryException(HttpStatus.BAD_REQUEST, "같은 날짜·시작 시각의 시간대가 겹쳐요.");
            }
        }
        return request.slots().stream()
                .sorted(Comparator.comparing(Slot::date).thenComparing(Slot::startsAt))
                .toList();
    }

    /**
     * [P] 처음부터 팔 수 없는 행사를 받지 않는다. 방문 시간대마다 판매는 그 시간대 시작에 끝나므로(EntryTicketService)
     * 접수는 첫 시간대 시작 전에 열리고, 마지막 시간대 시작 뒤로 넘기지 않으며, 이미 지난 시간대와 지난 마감은 받지 않는다.
     */
    private void requireSellable(EntryRegistrationRequest request, List<Slot> slots) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (request.endDate().isBefore(now.toLocalDate())) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "행사 종료일이 이미 지났어요. 행사 기간을 확인해 주세요.");
        }
        if (!request.bookingClosesAt().isAfter(now)) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "예약 접수 종료 시각이 이미 지났어요.");
        }
        LocalDateTime firstStart = startOf(slots.get(0));
        LocalDateTime lastStart = startOf(slots.get(slots.size() - 1));
        if (!firstStart.isAfter(now)) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "이미 지난 방문 시간대는 등록할 수 없어요. 방문 날짜와 시각을 확인해 주세요.");
        }
        if (!request.bookingOpensAt().isBefore(firstStart)) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "예약 접수 시작은 모든 방문 시간대 시작보다 빨라야 해요.");
        }
        if (request.bookingClosesAt().isAfter(lastStart)) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "예약 접수 종료는 마지막 방문 시간대 시작보다 늦을 수 없어요.");
        }
    }

    private static LocalDateTime startOf(Slot slot) {
        return LocalDateTime.of(slot.date(), slot.startsAt().withSecond(0).withNano(0));
    }

    static String validPoster(String posterUrl) {
        if (posterUrl == null || posterUrl.isBlank()) {
            return null;
        }
        String poster = posterUrl.trim();
        if (!ImageUrls.isAllowed(poster)) {
            throw new EntryException(HttpStatus.BAD_REQUEST, "포스터는 http 또는 https 주소를 입력하거나 이미지 파일을 올려 주세요.");
        }
        return poster;
    }
}
