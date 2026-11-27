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

    public record Listing(OffsetDateTime serverNow, List<Event> events) {}

    public record Detail(OffsetDateTime serverNow, Event event, TicketingLayout layout, boolean bookingEnabled) {}

    public record Event(long id, String title, String category, String venue, String address,
                        String description, String imageUrl, Integer minPrice, Integer maxPrice,
                        OffsetDateTime opensAt, OffsetDateTime closesAt, int maxPerMember,
                        LocalDate startDate, LocalDate endDate, boolean ended,
                        long eventId) {
        static Event from(TicketingListingRow row) {
            return new Event(row.id(), row.title(), row.category(), row.venue(), row.address(),
                    row.description(), row.imageUrl(), row.minPrice(), row.maxPrice(),
                    row.opensAt().atZone(Policy.ZONE).toOffsetDateTime(),
                    row.closesAt().atZone(Policy.ZONE).toOffsetDateTime(), row.maxPerMember(),
                    row.startDate(), row.endDate(), row.ended(), row.eventId());
        }
    }

    public Listing list() {
        ZonedDateTime now = ZonedDateTime.now(Policy.ZONE);
        var events = mapper.findOpenOrUpcoming(now.toLocalDateTime()).stream().map(Event::from).toList();
        return new Listing(now.toOffsetDateTime(), events);
    }

    @Transactional(readOnly = true)
    public Detail findDetail(long id) {
        var row = mapper.findPublishedById(id);
        if (row == null) return null;

        var size = mapper.findLayoutSize(row.layoutId());
        var layout = size == null ? null : new TicketingLayout(size.columns(), size.rows(),
                mapper.findSeats(row.layoutId()), mapper.findFacilities(row.layoutId()));
        return new Detail(OffsetDateTime.now(Policy.ZONE), Event.from(row), layout, bookingEnabled);
    }
}
