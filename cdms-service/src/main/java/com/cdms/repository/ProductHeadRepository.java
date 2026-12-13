package com.cdms.repository;

import com.cdms.entity.ProductHead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface ProductHeadRepository extends JpaRepository<ProductHead, Long> {

    /**
     * Atomically records "this is now the latest version of the product" if, and only if, it is new. JPQL cannot
     * express INSERT ... ON CONFLICT ... WHERE, so this one statement is native SQL.
     *
     * <p>A version is NEW when its content hash differs from the head's AND (source timestamp, content hash) is
     * greater than the head's. The WHERE of the DO UPDATE is evaluated while holding the head row lock, so
     * concurrent writers of the same product (poller, Excel uploads) are serialised and each distinct version is
     * accepted at most once. The row lock is held until the surrounding transaction commits; the history row is
     * inserted (via {@link ProductChangeRepository}) in that same transaction.
     *
     * @return the new version number (1 for a new product), or null when the input is a duplicate or stale
     */
    String ADVANCE_SQL = """
            INSERT INTO product_head AS h (product_id, version, content_hash, source_updated_at)
            VALUES (:productId, 1, :contentHash, :updatedAt)
            ON CONFLICT (product_id) DO UPDATE
               SET version           = h.version + 1,
                   content_hash      = EXCLUDED.content_hash,
                   source_updated_at = EXCLUDED.source_updated_at,
                   updated_at        = now()
             WHERE h.content_hash <> EXCLUDED.content_hash
               AND (EXCLUDED.source_updated_at, EXCLUDED.content_hash) > (h.source_updated_at, h.content_hash)
            RETURNING version
            """;

    /** Read-only view of the head columns needed by the pre-filter (no managed entities, no dirty checking). */
    interface HeadView {

        Long getProductId();

        int getVersion();

        String getContentHash();

        Instant getSourceUpdatedAt();
    }

    List<HeadView> findByProductIdIn(Collection<Long> productIds);

    @Transactional
    @Query(value = ADVANCE_SQL, nativeQuery = true)
    Integer advanceHead(@Param("productId") Long productId, @Param("contentHash") String contentHash,
                        @Param("updatedAt") Instant updatedAt);

    /**
     * Invariants of the stored data, computed in the database. One row, seven counters:
     * products, versions, duplicate_consecutive, version_gaps, time_regressions, head_mismatches, orphan_versions.
     */
    String INTEGRITY_SQL = """
            SELECT
              (SELECT count(*) FROM product_head)   AS products,
              (SELECT count(*) FROM product_change) AS versions,
              (SELECT count(*) FROM (
                  SELECT content_hash, lag(content_hash) OVER (PARTITION BY product_id ORDER BY version) AS prev
                    FROM product_change) t WHERE prev = content_hash)                         AS duplicate_consecutive,
              (SELECT count(*) FROM (
                  SELECT product_id FROM product_change GROUP BY product_id
                  HAVING min(version) <> 1 OR max(version) <> count(*)) t)                    AS version_gaps,
              (SELECT count(*) FROM (
                  SELECT source_updated_at AS ts,
                         lag(source_updated_at) OVER (PARTITION BY product_id ORDER BY version) AS prev
                    FROM product_change) t WHERE prev IS NOT NULL AND ts < prev)              AS time_regressions,
              (SELECT count(*) FROM product_head h
                 LEFT JOIN product_change c ON c.product_id = h.product_id AND c.version = h.version
                WHERE c.product_id IS NULL OR c.content_hash <> h.content_hash
                   OR c.source_updated_at <> h.source_updated_at)                             AS head_mismatches,
              (SELECT count(*) FROM (SELECT product_id, max(version) AS mv FROM product_change GROUP BY product_id) m
                 LEFT JOIN product_head h ON h.product_id = m.product_id
                WHERE h.product_id IS NULL OR h.version <> m.mv)                              AS orphan_versions
            """;

    @Query(value = INTEGRITY_SQL, nativeQuery = true)
    List<Object[]> integrityCounters();
}
