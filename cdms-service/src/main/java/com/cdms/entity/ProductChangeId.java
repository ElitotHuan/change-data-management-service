package com.cdms.entity;

import jakarta.persistence.EmbeddedId;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/** Composite primary key of {@link ProductChange}: (sku, version). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductChangeId implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long productId;
    private int version;
}
