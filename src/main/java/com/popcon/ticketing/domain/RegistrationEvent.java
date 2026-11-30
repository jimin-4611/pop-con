package com.popcon.ticketing.domain;

import com.popcon.upload.domain.ImageUrls;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;

@Entity
@Table(name = "event")
public class RegistrationEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "event_id")
    private Long id;

    private String title;
    private String normalizedTitle;
    private String category;
    private String saleType;
    private String source;
    private String status;
    private String description;
    private String posterUrl;
    private String posterSource;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer minPrice;
    private Integer maxPrice;
    private Long venueId;
    private Long ownerMemberId;
    private Long layoutId;
    private Integer maxPerMember;

    protected RegistrationEvent() {}

    public RegistrationEvent(String title,
            String normalizedTitle,
            String category, String description,
            String posterUrl, LocalDate startDate, LocalDate endDate, int minPrice, int maxPrice,
            long venueId, long ownerMemberId, long layoutId, int maxPerMember) {
        this.title = title;
        this.normalizedTitle = normalizedTitle;
        this.category = category;
        this.saleType = "SEAT";
        this.source = "INTERNAL";
        this.status = "PENDING";
        this.description = description;
        this.posterUrl = posterUrl;
        this.posterSource = ImageUrls.posterSource(posterUrl);
        this.startDate = startDate;
        this.endDate = endDate;
        this.minPrice = minPrice;
        this.maxPrice = maxPrice;
        this.venueId = venueId;
        this.ownerMemberId = ownerMemberId;
        this.layoutId = layoutId;
        this.maxPerMember = maxPerMember;
    }

    public Long id() {
        return id;
    }
}
