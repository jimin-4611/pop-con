package com.popcon.event.dto;

import com.popcon.event.domain.Event;
import com.popcon.event.domain.EventLink;
import com.popcon.event.domain.EventOperatingHour;
import com.popcon.event.domain.Venue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static com.popcon.event.dto.EventSummaryResponse.blankToNull;

/**
 * [C-05] 행사 상세 JSON. 없는 값은 null (화면에서 숨김).
 * 예매처 링크는 http/https만 내려준다 (javascript: 등 차단).
 */
public record EventDetailResponse(
        Long id,
        String title,
        String category,
        String categoryLabel,
        String genreName,
        String saleType,
        String saleTypeLabel,
        String source,
        String posterUrl,
        String description,
        String ageRating,
        Integer runningMinutes,
        LocalDate startDate,
        LocalDate endDate,
        String periodLabel,
        Integer minPrice,
        Integer maxPrice,
        String priceLabel,
        String organizerName,
        String sourceUrl,
        long viewCount,
        int wishCount,
        String badge,
        VenueInfo venue,
        String regionLabel,
        List<OperatingHour> operatingHours,
        List<Link> links,
        List<String> tags,
        /** [P][C-10] 주최 측 행사 공지. 없으면 null */
        String notice,
        /** [P][T] 예매 시작·종료 (예매가 없는 행사는 null) */
        LocalDateTime bookingOpensAt,
        LocalDateTime bookingClosesAt
) {
    public record VenueInfo(String name, String address, BigDecimal lat, BigDecimal lng) {
    }

    public record OperatingHour(int dayOfWeek, String dayLabel, String openTime, String closeTime) {
    }

    public record Link(String provider, String url) {
    }

    public static EventDetailResponse from(EventDetailView v) {
        Event e = v.getEvent();
        Venue venue = v.getVenue();
        return new EventDetailResponse(
                e.getEventId(),
                e.getTitle(),
                e.getCategory() == null ? null : e.getCategory().name(),
                e.getCategory() == null ? null : e.getCategory().getLabel(),
                blankToNull(v.getGenreName()),
                e.getSaleType(),
                v.getSaleTypeLabel(),
                e.getSource(),
                blankToNull(e.getPosterUrl()),
                blankToNull(e.getDescription()),
                blankToNull(e.getAgeRating()),
                e.getRunningMinutes(),
                e.getStartDate(),
                e.getEndDate(),
                v.getPeriodLabel(),
                e.getMinPrice(),
                e.getMaxPrice(),
                EventSummaryResponse.priceOrNull(e.getMinPrice(), e.getPriceText(), v.getPriceLabel()),
                blankToNull(e.getOrganizerName()),
                safe(e.getSourceUrl()),
                e.getViewCount(),
                e.getWishCount(),
                blankToNull(v.getBadge()),
                venue == null ? null : new VenueInfo(venue.getName(), blankToNull(venue.getAddress()),
                        venue.getLat(), venue.getLng()),
                blankToNull(v.getRegionLabel()),
                v.getOperatingHours().stream().map(EventDetailResponse::hour).toList(),
                v.getLinks().stream().filter(EventLink::isSafeUrl)
                        .map(l -> new Link(l.getProvider(), l.getUrl())).toList(),
                v.getTags(),
                blankToNull(e.getNotice()),
                e.getBookingOpensAt(),
                e.getBookingClosesAt());
    }

    private static OperatingHour hour(EventOperatingHour h) {
        return new OperatingHour(h.getDayOfWeek(), h.getDayLabel(),
                h.getOpenTime() == null ? null : h.getOpenTime().toString(),
                h.getCloseTime() == null ? null : h.getCloseTime().toString());
    }

    private static String safe(String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://")) ? url : null;
    }
}
