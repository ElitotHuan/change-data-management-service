package com.cdms.service;

import com.cdms.repository.ProductHeadRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies the "exactly once / no old data" invariants straight from the database. Every counter must be zero.
 * Used by {@code GET /api/v1/admin/integrity}, the integration tests and the spike-test verifier.
 */
@Service
public class IntegrityChecker {

    public record Report(boolean ok, long products, long versions, long duplicateConsecutiveVersions,
                         long versionGaps, long timeRegressions, long headMismatches, long orphanVersions) {
    }

    private final ProductHeadRepository heads;

    public IntegrityChecker(ProductHeadRepository heads) {
        this.heads = heads;
    }

    @Transactional(readOnly = true)
    public Report check() {
        Object[] row = heads.integrityCounters().get(0);
        long products = number(row[0]);
        long versions = number(row[1]);
        long duplicates = number(row[2]);
        long gaps = number(row[3]);
        long regressions = number(row[4]);
        long headMismatches = number(row[5]);
        long orphans = number(row[6]);
        boolean ok = duplicates == 0 && gaps == 0 && regressions == 0 && headMismatches == 0 && orphans == 0;
        return new Report(ok, products, versions, duplicates, gaps, regressions, headMismatches, orphans);
    }

    private static long number(Object value) {
        return ((Number) value).longValue();
    }
}
