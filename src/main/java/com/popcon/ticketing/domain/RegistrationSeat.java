package com.popcon.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "layout_seat")
public class RegistrationSeat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "seat_id")
    private Long id;

    private Long layoutId;
    private String name;
    private Integer gridColumn;
    private Integer gridRow;
    private Integer price;

    protected RegistrationSeat() {}

    public RegistrationSeat(Long layoutId, String name, Integer gridColumn, Integer gridRow, Integer price) {
        this.layoutId = layoutId;
        this.name = name;
        this.gridColumn = gridColumn;
        this.gridRow = gridRow;
        this.price = price;
    }

    public Long id() {
        return id;
    }
}
