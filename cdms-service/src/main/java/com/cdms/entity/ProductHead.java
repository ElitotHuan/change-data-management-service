package com.cdms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;

/**
 * Pointer to the latest stored version of a product, and the row lock that serializes concurrent writers of that
 * product.
 */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Getter
@Setter
@Table(name = "product_head")
public class ProductHead {
    @Id
    @Column(name = "product_id")
    private Long productId;

    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "content_hash", nullable = false)
    private String contentHash;

    @Column(name = "source_updated_at", nullable = false)
    private Instant sourceUpdatedAt;

    @Column(name = "updated_at", insertable = false, updatable = false)
    private Instant updatedAt;
}
