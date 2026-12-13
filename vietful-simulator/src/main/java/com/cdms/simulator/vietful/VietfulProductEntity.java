package com.cdms.simulator.vietful;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

@Builder
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Entity
@Table(name = "vietful_product")
public class VietfulProductEntity implements Persistable<Long> {
    @Id
    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "sku", nullable = false, unique = true)
    private String sku;

    @Column(name = "partner_sku", nullable = false, unique = true)
    private String partnerSku;

    @Column(name = "product_name")
    private String productName;

    @Column(name = "asset_type")
    private String assetType;

    @Column(name = "has_serial")
    private boolean hasSerial;

    @Column(name = "has_expiration")
    private boolean hasExpiration;

    @Column(name = "color")
    private String color;

    @Column(name = "size")
    private String size;

    @Column(name = "description")
    private String description;

    @Column(name = "is_active")
    private boolean isActive;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "units", columnDefinition = "text[]")
    private String[] units;

    @Column(name = "created_at", nullable = false)
    @CreationTimestamp
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    @UpdateTimestamp
    private Instant updatedAt;

    @Transient
    private boolean isNew;

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public @Nullable Long getId() {
        return productId;
    }
}
