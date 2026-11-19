package com.popcon.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "layout_object")
public class RegistrationObject {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "object_id")
    private Long id;

    private Long layoutId;
    private String objectType;
    private String name;
    private Integer gridColumn;
    private Integer gridRow;
    private Integer widthCells;
    private Integer heightCells;

    protected RegistrationObject() {}

    public RegistrationObject(Long layoutId, String objectType, String name, Integer gridColumn, Integer gridRow, Integer widthCells, Integer heightCells) {
        this.layoutId = layoutId;
        this.objectType = objectType;
        this.name = name;
        this.gridColumn = gridColumn;
        this.gridRow = gridRow;
        this.widthCells = widthCells;
        this.heightCells = heightCells;
    }

    public Long id() {
        return id;
    }
}
