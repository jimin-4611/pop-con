package com.popcon.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "venue")
public class RegistrationVenue {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "venue_id")
    private Long id;

    private String name;
    private String address;
    private Long createdBy;

    protected RegistrationVenue() {}

    public RegistrationVenue(String name, String address, Long createdBy) {
        this.name = name;
        this.address = address;
        this.createdBy = createdBy;
    }

    public Long id() {
        return id;
    }
}
