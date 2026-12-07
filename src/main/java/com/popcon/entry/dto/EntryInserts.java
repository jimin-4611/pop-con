package com.popcon.entry.dto;

import com.popcon.upload.domain.ImageUrls;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * [P] 일반예매 등록·입장권 구매 INSERT 파라미터. MyBatis가 useGeneratedKeys로 id 필드를 채운다.
 */
public final class EntryInserts {

    private EntryInserts() {
    }

    public static class NewVenue {
        private Long venueId;
        private final String name;
        private final String address;
        private final long createdBy;
        /** [P] 주소에서 찾은 시·도/시·군·구 코드 (못 찾으면 null) */
        private final String sidoCode;
        private final String sigunguCode;

        public NewVenue(String name, String address, long createdBy, String sidoCode, String sigunguCode) {
            this.name = name;
            this.address = address;
            this.createdBy = createdBy;
            this.sidoCode = sidoCode;
            this.sigunguCode = sigunguCode;
        }

        public Long getVenueId() { return venueId; }
        public void setVenueId(Long venueId) { this.venueId = venueId; }
        public String getName() { return name; }
        public String getAddress() { return address; }
        public long getCreatedBy() { return createdBy; }
        public String getSidoCode() { return sidoCode; }
        public String getSigunguCode() { return sigunguCode; }
    }

    public static class NewEntryEvent {
        private Long eventId;
        private final String title;
        private final String normalizedTitle;
        private final String category;
        private final String description;
        private final String posterUrl;
        private final LocalDate startDate;
        private final LocalDate endDate;
        private final int price;
        private final long venueId;
        private final long ownerMemberId;
        private final int maxPerMember;
        private final LocalDateTime bookingOpensAt;
        private final LocalDateTime bookingClosesAt;

        public NewEntryEvent(String title, String normalizedTitle, String category, String description,
                             String posterUrl, LocalDate startDate, LocalDate endDate, int price, long venueId,
                             long ownerMemberId, int maxPerMember, LocalDateTime bookingOpensAt,
                             LocalDateTime bookingClosesAt) {
            this.title = title;
            this.normalizedTitle = normalizedTitle;
            this.category = category;
            this.description = description;
            this.posterUrl = posterUrl;
            this.startDate = startDate;
            this.endDate = endDate;
            this.price = price;
            this.venueId = venueId;
            this.ownerMemberId = ownerMemberId;
            this.maxPerMember = maxPerMember;
            this.bookingOpensAt = bookingOpensAt;
            this.bookingClosesAt = bookingClosesAt;
        }

        public Long getEventId() { return eventId; }
        public void setEventId(Long eventId) { this.eventId = eventId; }
        public String getTitle() { return title; }
        public String getNormalizedTitle() { return normalizedTitle; }
        public String getCategory() { return category; }
        public String getDescription() { return description; }
        public String getPosterUrl() { return posterUrl; }
        public String getPosterSource() { return ImageUrls.posterSource(posterUrl); }
        public LocalDate getStartDate() { return startDate; }
        public LocalDate getEndDate() { return endDate; }
        public int getPrice() { return price; }
        public long getVenueId() { return venueId; }
        public long getOwnerMemberId() { return ownerMemberId; }
        public int getMaxPerMember() { return maxPerMember; }
        public LocalDateTime getBookingOpensAt() { return bookingOpensAt; }
        public LocalDateTime getBookingClosesAt() { return bookingClosesAt; }
    }

    public static class NewSchedule {
        private Long scheduleId;
        private final long eventId;
        private final int roundNo;
        private final LocalDateTime startsAt;
        private final LocalDateTime endsAt;

        public NewSchedule(long eventId, int roundNo, LocalDateTime startsAt, LocalDateTime endsAt) {
            this.eventId = eventId;
            this.roundNo = roundNo;
            this.startsAt = startsAt;
            this.endsAt = endsAt;
        }

        public Long getScheduleId() { return scheduleId; }
        public void setScheduleId(Long scheduleId) { this.scheduleId = scheduleId; }
        public long getEventId() { return eventId; }
        public int getRoundNo() { return roundNo; }
        public LocalDateTime getStartsAt() { return startsAt; }
        public LocalDateTime getEndsAt() { return endsAt; }
    }

    public static class NewEntryHold {
        private Long holdId;
        private final long ticketTypeId;
        private final long memberId;
        private final int qty;
        private final int unitPrice;
        private final LocalDateTime expiresAt;

        public NewEntryHold(long ticketTypeId, long memberId, int qty, int unitPrice, LocalDateTime expiresAt) {
            this.ticketTypeId = ticketTypeId;
            this.memberId = memberId;
            this.qty = qty;
            this.unitPrice = unitPrice;
            this.expiresAt = expiresAt;
        }

        public Long getHoldId() { return holdId; }
        public void setHoldId(Long holdId) { this.holdId = holdId; }
        public long getTicketTypeId() { return ticketTypeId; }
        public long getMemberId() { return memberId; }
        public int getQty() { return qty; }
        public int getUnitPrice() { return unitPrice; }
        public LocalDateTime getExpiresAt() { return expiresAt; }
    }
}
