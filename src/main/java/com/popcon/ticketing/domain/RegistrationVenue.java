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
    /** [P] 주소에서 찾은 시·도/시·군·구 코드 (못 찾으면 null, AddressRegionResolver) */
    private String sidoCode;
    private String sigunguCode;

    protected RegistrationVenue() {}

    public RegistrationVenue(String name, String address, Long createdBy, String sidoCode, String sigunguCode) {
        this.name = name;
        this.address = address;
        this.createdBy = createdBy;
        this.sidoCode = sidoCode;
        this.sigunguCode = sigunguCode;
    }

    public Long id() {
        return id;
    }
}
