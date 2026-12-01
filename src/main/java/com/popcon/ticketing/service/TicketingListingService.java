package com.popcon.ticketing.service;

import com.popcon.common.constant.Policy;
import com.popcon.ticketing.dto.TicketingLayout;
import com.popcon.ticketing.dto.TicketingListingRow;
import com.popcon.ticketing.mapper.TicketingListingMapper;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;

@Service
public class TicketingListingService {
    private final TicketingListingMapper mapper;
    private final boolean bookingEnabled;

    public TicketingListingService(TicketingListingMapper mapper, Environment environment) {
        this.mapper = mapper;
        this.bookingEnabled = environment.acceptsProfiles(Profiles.of("cluster"));
    }

    /** entries: [P] 일반예매 페이지에만 싣는 인원 예약(입장권) 행사. 티켓팅 페이지는 빈 목록 */
    public record Listing(OffsetDateTime serverNow, List<Event> events, List<EntryItem> entries) {}

    /** [P] 인원 예약(입장권) 행사. 상세는 행사 상세(eventId)에서 회차를 골라 예매한다 */
    public record EntryItem(long eventId, String title, String category, String venue, String address,
                            String imageUrl, Integer minPrice, Integer maxPrice, OffsetDateTime opensAt,
                            OffsetDateTime closesAt, int maxPerMember, LocalDate startDate, LocalDate endDate) {
        static EntryItem from(TicketingListingMapper.EntryListingRow r) {
            return new EntryItem(r.eventId(), r.title(), r.category(), r.venue(), r.address(), r.imageUrl(),
                    r.minPrice(), r.maxPrice(), offset(r.opensAt()), offset(r.closesAt()), r.maxPerMember(),
                    r.startDate(), r.endDate());
        }
    }

    /** rounds: [P][T] 같은 행사의 회차들 (회차 고르기). 회차 없는 예전 공연은 빈 목록 */
    /** useWaitingRoom: false면 일반예매 (대기실 없이 바로 좌석을 고른다) */
    public record Detail(OffsetDateTime serverNow, Event event, TicketingLayout layout, boolean bookingEnabled,
                         List<Round> rounds, boolean useWaitingRoom) {}

    /**
     * eventId: 판매 단위인 이 회차의 행사 (선점·대기열·추첨). headEventId: 행사 상세로 가는 대표(1회차) 행사.
     * 목록에서는 대표 행사만 나오고 opensAt·closesAt은 회차 묶음 전체(가장 이른 오픈, 가장 늦은 마감)다.
     */
    public record Event(long id, String title, String category, String venue, String address,
                        String description, String imageUrl, Integer minPrice, Integer maxPrice,
                        OffsetDateTime opensAt, OffsetDateTime closesAt, int maxPerMember,
                        LocalDate startDate, LocalDate endDate, boolean ended,
                        long eventId, long headEventId, Integer roundNo, OffsetDateTime showStartsAt,
                        int roundCount) {
        static Event from(TicketingListingRow row) {
            return new Event(row.id(), row.title(), row.category(), row.venue(), row.address(),
                    row.description(), row.imageUrl(), row.minPrice(), row.maxPrice(),
                    offset(row.opensAt()), offset(row.closesAt()), row.maxPerMember(),
                    row.startDate(), row.endDate(), row.ended(), row.eventId(), row.headEventId(), row.roundNo(),
                    offset(row.showStartsAt()), row.roundCount());
        }
    }

    /** open: 판매 중이거나 오픈 예정 (마감 전) */
    public record Round(long ticketingId, int roundNo, OffsetDateTime startsAt, OffsetDateTime endsAt,
                        OffsetDateTime opensAt, OffsetDateTime closesAt, boolean open, int available, int holding) {}

    private static OffsetDateTime offset(LocalDateTime time) {
        return time == null ? null : time.atZone(Policy.ZONE).toOffsetDateTime();
    }

    /** 티켓팅 페이지: 대기실을 쓰는 좌석 행사만 */
    public Listing list() {
        ZonedDateTime now = ZonedDateTime.now(Policy.ZONE);
        var events = mapper.findOpenOrUpcoming(now.toLocalDateTime(), true).stream().map(Event::from).toList();
        return new Listing(now.toOffsetDateTime(), events, List.of());
    }

    /** [P] 일반예매 페이지: 대기실 없는 좌석 행사 + 인원 예약(입장권) 행사 */
    public Listing listGeneral() {
        ZonedDateTime now = ZonedDateTime.now(Policy.ZONE);
        var seats = mapper.findOpenOrUpcoming(now.toLocalDateTime(), false).stream().map(Event::from).toList();
        var entries = mapper.findEntryOpenOrUpcoming(now.toLocalDateTime()).stream().map(EntryItem::from).toList();
        return new Listing(now.toOffsetDateTime(), seats, entries);
    }

    @Transactional(readOnly = true)
    public Detail findDetail(long id) {
        var row = mapper.findPublishedById(id);
        if (row == null) return null;

        var size = mapper.findLayoutSize(row.layoutId());
        var layout = size == null ? null : new TicketingLayout(size.columns(), size.rows(),
                mapper.findSeats(row.layoutId()), mapper.findFacilities(row.layoutId()), size.editorDraft());
        LocalDateTime now = LocalDateTime.now(Policy.ZONE);
        var rounds = mapper.findRounds(row.headEventId()).stream()
                .map(r -> new Round(r.ticketingId(), r.roundNo(), offset(r.startsAt()), offset(r.endsAt()),
                        offset(r.opensAt()), offset(r.closesAt()), r.closesAt().isAfter(now),
                        r.available(), r.holding()))
                .toList();
        Boolean useWaitingRoom = mapper.findUseWaitingRoom(id);
        return new Detail(OffsetDateTime.now(Policy.ZONE), Event.from(row), layout, bookingEnabled, rounds,
                useWaitingRoom == null || useWaitingRoom);
    }
}
