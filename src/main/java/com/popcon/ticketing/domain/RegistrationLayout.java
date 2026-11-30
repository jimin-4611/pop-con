package com.popcon.ticketing.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "seat_layout")
public class RegistrationLayout {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "layout_id")
    private Long id;

    private Long ownerMemberId;
    private String name;
    private Integer gridColumns;
    private Integer gridRows;
    private String editorDraft;

    protected RegistrationLayout() {}

    public RegistrationLayout(Long ownerMemberId, String name, Integer gridColumns, Integer gridRows, String editorDraft) {
        this.ownerMemberId = ownerMemberId;
        this.name = name;
        this.gridColumns = gridColumns;
        this.gridRows = gridRows;
        this.editorDraft = editorDraft;
    }

    public Long id() {
        return id;
    }
}
