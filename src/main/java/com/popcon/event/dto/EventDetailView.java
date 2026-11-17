package com.popcon.event.dto;

import com.popcon.event.domain.Event;
import com.popcon.event.domain.EventLink;
import com.popcon.event.domain.EventOperatingHour;
import com.popcon.event.domain.Venue;

import java.util.List;

/** 행사 상세 화면 (C-05) 한 번에 넘기는 묶음 */
public class EventDetailView {

    private final Event event;
    private final Venue venue;
    private final String genreName;
    private final String regionLabel;
    private final List<EventOperatingHour> operatingHours;
    private final List<EventLink> links;
    private final List<String> tags;
    private final String badge;

    public EventDetailView(Event event, Venue venue, String genreName, String regionLabel,
                           List<EventOperatingHour> operatingHours, List<EventLink> links,
                           List<String> tags, String badge) {
        this.event = event;
        this.venue = venue;
        this.genreName = genreName;
        this.regionLabel = regionLabel;
        this.operatingHours = operatingHours;
        this.links = links;
        this.tags = tags;
        this.badge = badge;
    }

    public String getPriceLabel() {
        return EventFormats.price(event.getMinPrice(), event.getMaxPrice(), event.getPriceText());
    }

    public String getPeriodLabel() {
        return EventFormats.period(event.getStartDate(), event.getEndDate());
    }

    public String getSaleTypeLabel() {
        return switch (event.getSaleType()) {
            case "SEAT" -> "좌석 배치도 선택 (지정석)";
            case "ENTRY" -> "입장권";
            default -> "외부 예매처 / 정보 안내";
        };
    }

    public Event getEvent() { return event; }
    public Venue getVenue() { return venue; }
    public String getGenreName() { return genreName; }
    public String getRegionLabel() { return regionLabel; }
    public List<EventOperatingHour> getOperatingHours() { return operatingHours; }
    public List<EventLink> getLinks() { return links; }
    public List<String> getTags() { return tags; }
    public String getBadge() { return badge; }
}
