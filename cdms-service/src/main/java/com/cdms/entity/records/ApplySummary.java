package com.cdms.entity.records;

/**
 * What happened to a batch. {@code received = created + updated + duplicates + stale + raced + invalid}.
 *
 * <ul>
 *   <li>created / updated: a new version was stored (new product / changed product)</li>
 *   <li>duplicates: same content as the stored head - nothing stored</li>
 *   <li>stale: older than the stored head - nothing stored</li>
 *   <li>raced: passed the read-side check but lost to a concurrent writer at the database guard - nothing stored</li>
 *   <li>invalid: rejected before reaching the database (no sku / name, unreadable Excel row)</li>
 * </ul>
 */
public record ApplySummary(int received, int created, int updated, int duplicates, int stale, int raced, int invalid) {

    public static final ApplySummary EMPTY = new ApplySummary(0, 0, 0, 0, 0, 0, 0);

    public static ApplySummary invalidRows(int n) {
        return new ApplySummary(n, 0, 0, 0, 0, 0, n);
    }

    public ApplySummary plus(ApplySummary o) {
        return new ApplySummary(received + o.received, created + o.created, updated + o.updated,
                duplicates + o.duplicates, stale + o.stale, raced + o.raced, invalid + o.invalid);
    }
}
