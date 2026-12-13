package com.cdms.entity;

import com.cdms.entity.records.VietfulProduct;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * One stored version of a product: the append-only change history and the only place product data lives. A row is
 * inserted only after {@code ProductHeadRepository.advanceHead} accepted the version, so (sku, version) is unique by
 * construction. Rows are never updated.
 */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Entity
@Table(name = "product_change")
@IdClass(ProductChangeId.class)
public class ProductChange {

    @Id
    @Column(name = "product_id")
    private Long productId;
    @Id
    @Column(name = "version")
    private int version;

    @Column(name = "sku", nullable = false, unique = true)
    private String sku;
    @Column(name = "partner_sku")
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

    @Column(name = "source_created_at")
    private Instant sourceCreatedAt;

    @Column(name = "content_hash", nullable = false)
    private String contentHash;

    @Column(name = "source_updated_at", nullable = false)
    private Instant sourceUpdatedAt;

    /**
     * POLL, EXCEL: the mechanism that delivered this version first.
     */
    @Column(name = "source", nullable = false)
    private String source;

    @CreationTimestamp
    @Column(name = "recorded_at", insertable = false, updatable = false)
    private Instant recordedAt;

    /**
     * new instances are persisted with INSERT directly instead of merge (SELECT + INSERT).
     */
    @Transient
    private boolean isNew;

    public VietfulProduct toProduct() {
        return new VietfulProduct(productId, sku, partnerSku, productName, assetType, hasSerial, hasExpiration, color,
                size, description, isActive, units, sourceCreatedAt, sourceUpdatedAt);
    }


    public static ProductChange of(VietfulProduct product, int version, String contentHash, String source) {
        ProductChange c = new ProductChange();
        c.productId = product.productId();
        c.version = version;
        c.sku = product.sku();
        c.partnerSku = product.partnerSku();
        c.productName = product.productName();
        c.assetType = product.assetType();
        c.hasSerial = product.hasSerial();
        c.hasExpiration = product.hasExpiration();
        c.color = product.color();
        c.size = product.size();
        c.description = product.description();
        c.isActive = product.isActive();
        c.units = product.units();
        c.sourceCreatedAt = product.createdAt();
        c.contentHash = contentHash;
        c.sourceUpdatedAt = product.updatedAt();
        c.source = source;
        c.isNew = true;
        return c;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }
}
