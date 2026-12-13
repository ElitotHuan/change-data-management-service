package com.cdms.service;


import com.cdms.entity.UploadJob;
import com.cdms.entity.records.ApplySummary;
import com.cdms.repository.UploadJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Audit trail of Excel uploads (what was processed, with what outcome). Not needed for correctness. */
@Service
public class UploadJobStore {

    private static final Logger log = LoggerFactory.getLogger(UploadJobStore.class);

    public record Job(UUID id, String fileName, String fileSha256, String status, int rowsRead, int created,
                      int updated, int duplicates, int stale, int invalid, String error, Instant startedAt,
                      Instant finishedAt) {
    }

    private final UploadJobRepository repository;

    public UploadJobStore(UploadJobRepository repository) {
        this.repository = repository;
    }

    /** Jobs that were RUNNING when the process died are marked FAILED; the client's retry re-sends the file safely. */
    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedJobs() {
        try {
            int n = repository.failRunningJobs(Instant.now());
            if (n > 0) {
                log.warn("Marked {} interrupted upload job(s) as FAILED", n);
            }
        } catch (RuntimeException e) {
            log.warn("Could not clean up interrupted upload jobs: {}", e.toString());
        }
    }

    public void start(UUID id, String fileName, String sha256) {
        repository.save(UploadJob.start(id, fileName, sha256));
    }

    @Transactional
    public void complete(UUID id, int rowsRead, ApplySummary s) {
        repository.findById(id).ifPresent(job ->
                job.complete(rowsRead, s.created(), s.updated(), s.duplicates(), s.stale(), s.invalid()));
    }

    @Transactional
    public void fail(UUID id, String error) {
        repository.findById(id).ifPresent(job -> job.fail(error));
    }

    @Transactional(readOnly = true)
    public Optional<Job> find(UUID id) {
        return repository.findById(id).map(j -> new Job(j.getId(), j.getFileName(), j.getFileSha256(), j.getStatus(),
                j.getRowsRead(), j.getCreated(), j.getUpdated(), j.getDuplicates(), j.getStale(), j.getInvalid(),
                j.getError(), j.getStartedAt(), j.getFinishedAt()));
    }
}
