package com.popcon.event.dto;

import com.popcon.event.domain.Category;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 행사 목록 카드 한 장 (event + venue + region 조인 결과) */
public class EventCard {

    private Long eventId;
    private String title;
    private Category category;
    private String genreName;
    private String saleType;
    private String posterUrl;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer minPrice;
    private Integer maxPrice;
    private String priceText;
    private String venueName;
    private String venueAddress;
    private BigDecimal venueLat;
    private BigDecimal venueLng;
    private String sidoName;
    private String sigunguName;
    private long viewCount;
    private int wishCount;

    /** 서비스에서 서버 날짜 기준으로 채운다 */
    private String badge;
    /** [P][T] 예매 시작·종료 (예매가 없는 행사는 null) */
    private LocalDateTime bookingOpensAt;
    private LocalDateTime bookingClosesAt;

    public String getPriceLabel() {
        return EventFormats.price(minPrice, maxPrice, priceText);
    }

    public String getPeriodLabel() {
        return EventFormats.period(startDate, endDate);
    }

    public String getRegionLabel() {
        if (sidoName == null) {
            return "";
        }
        return sigunguName == null ? sidoName : sidoName + " " + sigunguName;
    }

    public Long getEventId() { return eventId; }
    public void setEventId(Long eventId) { this.eventId = eventId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public Category getCategory() { return category; }
    public void setCategory(Category category) { this.category = category; }
    public String getGenreName() { return genreName; }
    public void setGenreName(String genreName) { this.genreName = genreName; }
    public String getSaleType() { return saleType; }
    public void setSaleType(String saleType) { this.saleType = saleType; }
    public String getPosterUrl() { return posterUrl; }
    public void setPosterUrl(String posterUrl) { this.posterUrl = posterUrl; }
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
    public String getVenueName() { return venueName; }
    public void setVenueName(String venueName) { this.venueName = venueName; }
    public String getVenueAddress() { return venueAddress; }
    public void setVenueAddress(String venueAddress) { this.venueAddress = venueAddress; }
    public BigDecimal getVenueLat() { return venueLat; }
    public void setVenueLat(BigDecimal venueLat) { this.venueLat = venueLat; }
    public BigDecimal getVenueLng() { return venueLng; }
    public void setVenueLng(BigDecimal venueLng) { this.venueLng = venueLng; }
    public String getSidoName() { return sidoName; }
    public void setSidoName(String sidoName) { this.sidoName = sidoName; }
    public String getSigunguName() { return sigunguName; }
    public void setSigunguName(String sigunguName) { this.sigunguName = sigunguName; }
    public long getViewCount() { return viewCount; }
    public void setViewCount(long viewCount) { this.viewCount = viewCount; }
    public int getWishCount() { return wishCount; }
    public void setWishCount(int wishCount) { this.wishCount = wishCount; }
    public LocalDateTime getBookingOpensAt() { return bookingOpensAt; }
    public void setBookingOpensAt(LocalDateTime bookingOpensAt) { this.bookingOpensAt = bookingOpensAt; }
    public LocalDateTime getBookingClosesAt() { return bookingClosesAt; }
    public void setBookingClosesAt(LocalDateTime bookingClosesAt) { this.bookingClosesAt = bookingClosesAt; }
    public String getBadge() { return badge; }
    public void setBadge(String badge) { this.badge = badge; }
}
