package com.popcon.event.domain;

import java.math.BigDecimal;

/** venue 테이블 */
public class Venue {

    private Long venueId;
    private String name;
    private String address;
    private String sidoCode;
    private String sigunguCode;
    private BigDecimal lat;
    private BigDecimal lng;

    public Long getVenueId() { return venueId; }
    public void setVenueId(Long venueId) { this.venueId = venueId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getSidoCode() { return sidoCode; }
    public void setSidoCode(String sidoCode) { this.sidoCode = sidoCode; }
    public String getSigunguCode() { return sigunguCode; }
    public void setSigunguCode(String sigunguCode) { this.sigunguCode = sigunguCode; }
    public BigDecimal getLat() { return lat; }
    public void setLat(BigDecimal lat) { this.lat = lat; }
    public BigDecimal getLng() { return lng; }
    public void setLng(BigDecimal lng) { this.lng = lng; }

    public boolean isHasLocation() {
        return lat != null && lng != null;
    }
}
