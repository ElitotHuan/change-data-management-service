package com.cdms.entity.records;


import com.cdms.entity.ProductChange;

import java.time.Instant;

/** Read model of a stored product version, as returned by the query API. */
public final class ProductRows {

    public record Version(Long productId, int version, String contentHash, Instant sourceUpdatedAt, String source,
                          Instant recordedAt, VietfulProduct data) {
    }

    private ProductRows() {
    }

    public static Version of(ProductChange c) {
        return new Version(c.getProductId(), c.getVersion(), c.getContentHash(), c.getSourceUpdatedAt(), c.getSource(),
                c.getRecordedAt(), c.toProduct());
    }
}
