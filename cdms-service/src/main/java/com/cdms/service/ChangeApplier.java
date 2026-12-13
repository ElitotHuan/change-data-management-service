package com.cdms.service;


import com.cdms.config.constant.Source;
import com.cdms.entity.ProductChange;
import com.cdms.entity.records.ApplySummary;
import com.cdms.entity.records.VietfulProduct;
import com.cdms.repository.ProductChangeRepository;
import com.cdms.repository.ProductHeadRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;


/**
 * The single write path of CDMS. Polling and Excel uploads both end up here, which is what makes the
 * "store only new data, exactly once" guarantee independent of how the data arrived. Products are keyed by
 * {@code productId} (Vietful's immutable primary key): a sku rename is a new version of the same product.
 *
 * <p>How it works
 * <ol>
 *   <li>Rows are normalised, fingerprinted ({@link VietfulProduct#contentHash()}) and sorted by product id, so
 *       concurrent batches always lock product rows in the same order (no deadlocks).</li>
 *   <li>Read-side filter: one query loads the current head of every product in the batch; rows identical to the head
 *       (duplicate) or older than it (stale) are dropped without any write.</li>
 *   <li>Authoritative write: {@link ProductHeadRepository#advanceHead} atomically accepts a version only if it still
 *       differs from and is newer than the head, evaluated under the head row lock. Whatever the read-side filter
 *       missed because of a concurrent writer is rejected here. Accepted versions are stored as {@link ProductChange}
 *       entities (one JDBC batch at commit).</li>
 *   <li>The whole batch (and the optional {@code inSameTransaction} hook, e.g. a polling checkpoint) is one
 *       transaction: all or nothing, so a crash never leaves half a batch behind.</li>
 * </ol>
 * Delivery is at-least-once everywhere; this class turns it into exactly-once storage.
 */
@Service
public class ChangeApplier {

    private static final Logger log = LoggerFactory.getLogger(ChangeApplier.class);
    private static final int MAX_ATTEMPTS = 5;
    private static final int IN_CLAUSE_LIMIT = 1000;

    /**
     * Total order used for "newer": (source timestamp, content hash). The hash only breaks exact timestamp ties.
     */
    private static final Comparator<Row> ROW_ORDER = Comparator.comparingLong((Row a) -> a.product.productId())
            .thenComparing(a -> a.product().updatedAt()).thenComparing(Row::hash);

    private final ProductHeadRepository heads;
    private final ProductChangeRepository changes;
    private final TransactionTemplate tx;
    private final MeterRegistry meters;

    public ChangeApplier(ProductHeadRepository heads, ProductChangeRepository changes,
                         PlatformTransactionManager txManager, MeterRegistry meters) {
        this.heads = heads;
        this.changes = changes;
        this.tx = new TransactionTemplate(txManager);
        this.meters = meters;
    }

    public ApplySummary apply(List<VietfulProduct> incoming, Source source, Instant receivedAt) {
        return apply(incoming, source, receivedAt, null);
    }

    /**
     * Applies a batch atomically.
     *
     * @param receivedAt        used as the version timestamp of rows that carry none (e.g. Excel without updated_at)
     * @param inSameTransaction optional hook executed in the same transaction (the poller advances its checkpoint here)
     */
    public ApplySummary apply(List<VietfulProduct> incoming, Source source, Instant receivedAt,
                              Runnable inSameTransaction) {
        Prepared prepared = prepare(incoming, receivedAt);
        for (int attempt = 1; ; attempt++) {
            try {
                ApplySummary summary = tx.execute(status -> {
                    ApplySummary s = applyBatch(prepared, source);
                    if (inSameTransaction != null) {
                        inSameTransaction.run();
                    }
                    return s;
                });
                record(source, summary);
                return summary;
            } catch (ConcurrencyFailureException e) {
                // deadlock / serialization failure: the transaction was rolled back, retrying is safe
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
                log.info("Retrying {} batch after concurrency failure (attempt {}): {}", source, attempt, e.getMessage());
                pause(attempt * 25L);
            }
        }
    }

    private ApplySummary applyBatch(Prepared prepared, Source source) {
        Map<Long, Head> snapshot = loadHeads(prepared.rows());
        List<ProductChange> accepted = new ArrayList<>();
        int created = 0;
        int updated = 0;
        int duplicates = 0;
        int stale = 0;
        int raced = 0;
        for (Row row : prepared.rows()) {
            VietfulProduct p = row.product();
            Head head = snapshot.get(p.productId());
            if (head != null) {
                if (head.hash().equals(row.hash())) {
                    duplicates++;
                    continue;
                }
                if (compareOrder(p.updatedAt(), row.hash(), head.updatedAt(), head.hash()) <= 0) {
                    stale++;
                    continue;
                }
            }
            Integer version = heads.advanceHead(p.productId(), row.hash(), p.updatedAt());
            if (version == null) {
                raced++;
                snapshot.remove(p.productId());
            } else {
                accepted.add(ProductChange.of(p, version, row.hash(), source.name()));
                snapshot.put(p.productId(), new Head(version, row.hash(), p.updatedAt()));
                if (version == 1) {
                    created++;
                } else {
                    updated++;
                }
            }
        }
        // persisted after the loop on purpose: pending inserts would be auto-flushed before every native query above
        changes.saveAll(accepted);
        int received = prepared.rows().size() + prepared.invalid();
        return new ApplySummary(received, created, updated, duplicates, stale, raced, prepared.invalid());
    }

    private Map<Long, Head> loadHeads(List<Row> rows) {
        Map<Long, Head> snapshot = new HashMap<>();
        List<Long> ids = rows.stream().map(r -> r.product().productId()).distinct().toList();
        for (int from = 0; from < ids.size(); from += IN_CLAUSE_LIMIT) {
            Collection<Long> part = ids.subList(from, Math.min(ids.size(), from + IN_CLAUSE_LIMIT));
            for (ProductHeadRepository.HeadView h : heads.findByProductIdIn(part)) {
                snapshot.put(h.getProductId(), new Head(h.getVersion(), h.getContentHash(), h.getSourceUpdatedAt()));
            }
        }
        return snapshot;
    }

    private static Prepared prepare(List<VietfulProduct> incoming, Instant receivedAt) {
        Instant fallback = receivedAt.truncatedTo(ChronoUnit.MILLIS);
        List<Row> rows = new ArrayList<>(incoming.size());
        int invalid = 0;
        for (VietfulProduct raw : incoming) {
            if (raw == null) {
                invalid++;
                continue;
            }
            VietfulProduct p = raw.normalized();
            if (p.productId() == null || p.sku() == null) {
                invalid++;
                continue;
            }
            if (p.updatedAt() == null) {
                p = p.withUpdatedAt(fallback);
            }
            rows.add(new Row(p, p.contentHash()));
        }
        rows.sort(ROW_ORDER);
        return new Prepared(rows, invalid);
    }

    private static int compareOrder(Instant ts, String hash, Instant otherTs, String otherHash) {
        int c = ts.compareTo(otherTs);
        return c != 0 ? c : hash.compareTo(otherHash);
    }

    private void record(Source source, ApplySummary s) {
        count(source, "created", s.created());
        count(source, "updated", s.updated());
        count(source, "duplicate", s.duplicates());
        count(source, "stale", s.stale());
        count(source, "raced", s.raced());
        count(source, "invalid", s.invalid());
    }

    private void count(Source source, String outcome, int n) {
        if (n > 0) {
            meters.counter("cdms.changes", "source", source.name(), "outcome", outcome).increment(n);
        }
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record Row(VietfulProduct product, String hash) {
    }

    private record Prepared(List<Row> rows, int invalid) {
    }

    private record Head(int version, String hash, Instant updatedAt) {
    }
}
