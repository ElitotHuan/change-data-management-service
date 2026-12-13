package com.cdms.polling;


import com.cdms.entity.SyncCheckpoint;
import com.cdms.repository.SyncCheckpointRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/** Persistent polling progress: the watermark (max source timestamp fully processed) plus last-run diagnostics. */
@Service
public class CheckpointStore {

    public record Checkpoint(String source, Instant watermark, Instant lastRunAt, Instant lastSuccessAt,
                             String lastStatus, String lastError) {
    }

    private final SyncCheckpointRepository repository;

    public CheckpointStore(SyncCheckpointRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<Checkpoint> find(String source) {
        return repository.findById(source).map(c -> new Checkpoint(c.getSource(), c.getWatermark(), c.getLastRunAt(),
                c.getLastSuccessAt(), c.getLastStatus(), c.getLastError()));
    }

    /** Monotonic: never moves the watermark backwards. Joins the transaction of the page it covers. */
    @Transactional
    public void advance(String source, Instant watermark) {
        SyncCheckpoint checkpoint = repository.findById(source).orElseGet(() -> new SyncCheckpoint(source));
        checkpoint.advanceTo(watermark);
        repository.save(checkpoint);
    }

    @Transactional
    public void markRun(String source, boolean ok, String error) {
        SyncCheckpoint checkpoint = repository.findById(source).orElseGet(() -> new SyncCheckpoint(source));
        checkpoint.recordRun(ok, error);
        repository.save(checkpoint);
    }
}
