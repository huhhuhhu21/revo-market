package com.revo.backend.location.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;

/**
 * Danh mục địa giới hành chính trong phạm vi phục vụ (102 phường/xã TP.HCM).
 */
@Entity
@Table(name = "service_wards")
public class ServiceWard {

    public enum UnitType {
        PHUONG,
        XA
    }

    public enum ShippingZone {
        INNER,
        OUTER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "code", nullable = false, length = 64)
    private String code;

    @Column(name = "province", nullable = false, length = 100)
    private String province;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "unit_type", nullable = false, length = 16)
    private UnitType unitType;

    @Enumerated(EnumType.STRING)
    @Column(name = "zone", nullable = false, length = 16)
    private ShippingZone zone;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(
            name = "created_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime createdAt;

    @Column(
            name = "updated_at",
            nullable = false,
            insertable = false,
            updatable = false
    )
    private LocalDateTime updatedAt;

    protected ServiceWard() {
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getProvince() {
        return province;
    }

    public String getName() {
        return name;
    }

    public UnitType getUnitType() {
        return unitType;
    }

    public ShippingZone getZone() {
        return zone;
    }

    public boolean isActive() {
        return active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
