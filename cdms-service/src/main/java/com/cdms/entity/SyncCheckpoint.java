package com.cdms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;

/** Polling progress of one source: the watermark (max source timestamp fully processed) and last-run diagnostics. */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Getter
@Setter
@Table(name = "sync_checkpoint")
public class SyncCheckpoint {
    @Id
    @Column(name = "source")
    private String source;

    @Column(name = "watermark", nullable = false)
    private Instant watermark;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_status")
    private String lastStatus;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public SyncCheckpoint(String source) {
        this.source = source;
        this.watermark = Instant.EPOCH;
        this.updatedAt = Instant.now();
    }

    /** Monotonic: the watermark never moves backwards. */
    public void advanceTo(Instant candidate) {
        if (candidate.isAfter(watermark)) {
            watermark = candidate;
        }
        updatedAt = Instant.now();
    }

    public void recordRun(boolean ok, String error) {
        Instant now = Instant.now();
        lastRunAt = now;
        if (ok) {
            lastSuccessAt = now;
        }
        lastStatus = ok ? "OK" : "FAILED";
        lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
        updatedAt = now;
    }
}
