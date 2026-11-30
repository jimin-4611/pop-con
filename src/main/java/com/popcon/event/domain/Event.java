package com.popcon.event.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** event 테이블 (화면에서 쓰는 컬럼 위주. locked_fields 등 관리용 JSON 컬럼은 제외) */
public class Event {

    private Long eventId;
    private String title;
    private String normalizedTitle;
    private Category category;
    private Integer genreId;
    private String saleType;
    private String source;
    private String status;
    private String description;
    private String posterUrl;
    private String posterSource;
    private String ageRating;
    private Integer runningMinutes;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer minPrice;
    private Integer maxPrice;
    private String priceText;
    private Long venueId;
    private Long ownerMemberId;
    private Integer maxPerMember;
    private String organizerName;
    /** [P][C-10] 주최 측 행사 공지 (관계자 등록 행사만) */
    private String notice;
    /** [P][T] 예매 시작·종료 (지정석은 회차 티켓팅 중 가장 이른 오픈 ~ 가장 늦은 마감). 예매가 없으면 null */
    private LocalDateTime bookingOpensAt;
    private LocalDateTime bookingClosesAt;
    private String sourceUrl;
    private long viewCount;
    private int wishCount;
    private LocalDateTime approvedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getNormalizedTitle() { return normalizedTitle; }
    public void setNormalizedTitle(String normalizedTitle) { this.normalizedTitle = normalizedTitle; }
    public Category getCategory() { return category; }
    public void setCategory(Category category) { this.category = category; }
    public Integer getGenreId() { return genreId; }
    public void setGenreId(Integer genreId) { this.genreId = genreId; }
    public String getSaleType() { return saleType; }
    public void setSaleType(String saleType) { this.saleType = saleType; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getPosterUrl() { return posterUrl; }
    public void setPosterUrl(String posterUrl) { this.posterUrl = posterUrl; }
    public String getPosterSource() { return posterSource; }
    public void setPosterSource(String posterSource) { this.posterSource = posterSource; }
    public String getAgeRating() { return ageRating; }
    public void setAgeRating(String ageRating) { this.ageRating = ageRating; }
    public Integer getRunningMinutes() { return runningMinutes; }
    public void setRunningMinutes(Integer runningMinutes) { this.runningMinutes = runningMinutes; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public Integer getMinPrice() { return minPrice; }
    public void setMinPrice(Integer minPrice) { this.minPrice = minPrice; }
    public Integer getMaxPrice() { return maxPrice; }
    public void setMaxPrice(Integer maxPrice) { this.maxPrice = maxPrice; }
    public String getPriceText() { return priceText; }
    public void setPriceText(String priceText) { this.priceText = priceText; }
    public Long getVenueId() { return venueId; }
    public void setVenueId(Long venueId) { this.venueId = venueId; }
    public Long getOwnerMemberId() { return ownerMemberId; }
    public void setOwnerMemberId(Long ownerMemberId) { this.ownerMemberId = ownerMemberId; }
    public Integer getMaxPerMember() { return maxPerMember; }
    public void setMaxPerMember(Integer maxPerMember) { this.maxPerMember = maxPerMember; }
    public LocalDateTime getBookingOpensAt() { return bookingOpensAt; }
    public void setBookingOpensAt(LocalDateTime bookingOpensAt) { this.bookingOpensAt = bookingOpensAt; }
    public LocalDateTime getBookingClosesAt() { return bookingClosesAt; }
    public void setBookingClosesAt(LocalDateTime bookingClosesAt) { this.bookingClosesAt = bookingClosesAt; }
    public String getNotice() { return notice; }
    public void setNotice(String notice) { this.notice = notice; }
    public String getOrganizerName() { return organizerName; }
    public void setOrganizerName(String organizerName) { this.organizerName = organizerName; }
    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }
    public long getViewCount() { return viewCount; }
    public void setViewCount(long viewCount) { this.viewCount = viewCount; }
    public int getWishCount() { return wishCount; }
    public void setWishCount(int wishCount) { this.wishCount = wishCount; }
    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
