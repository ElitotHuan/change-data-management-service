package com.cdms.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Audit record of one Excel upload (what was processed, with what outcome).
 */
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Entity
@Getter
@Setter
@Table(name = "upload_job")
public class UploadJob {

    @Id
    @Column(name = "id")
    private UUID id;

    @Column(name = "file_name")
    private String fileName;

    @Column(name = "file_sha256")
    private String fileSha256;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "rows_read", nullable = false)
    private int rowsRead;

    @Column(name = "created", nullable = false)
    private int created;

    @Column(name = "updated", nullable = false)
    private int updated;

    @Column(name = "duplicates", nullable = false)
    private int duplicates;

    @Column(name = "stale", nullable = false)
    private int stale;

    @Column(name = "invalid", nullable = false)
    private int invalid;

    @Column(name = "error")
    private String error;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    public static UploadJob start(UUID id, String fileName, String fileSha256) {
        return UploadJob.builder()
                .id(id)
                .fileName(fileName)
                .fileSha256(fileSha256)
                .status("RUNNING")
                .startedAt(Instant.now())
                .build();

    }

    public void complete(int rowsRead, int created, int updated, int duplicates, int stale, int invalid) {
        this.status = "COMPLETED";
        this.rowsRead = rowsRead;
        this.created = created;
        this.updated = updated;
        this.duplicates = duplicates;
        this.stale = stale;
        this.invalid = invalid;
        this.finishedAt = Instant.now();
    }

    public void fail(String message) {
        this.status = "FAILED";
        this.error = message == null ? null : message.substring(0, Math.min(message.length(), 500));
        this.finishedAt = Instant.now();
    }

}
