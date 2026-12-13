package com.cdms.config;


import com.cdms.config.exception.OverloadedException;
import org.springframework.stereotype.Component;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Back-pressure for spikes: at most N batches write to the database at once. Excess callers wait (cheaply, on a
 * virtual thread) up to {@code acquire-timeout} and are then told to retry later, so a spike degrades into latency
 * and 429s instead of connection-pool exhaustion or lost data.
 */
@Component
public class WriteGate {

    private final Semaphore permits;
    private final long waitMillis;

    public WriteGate(CdmsProperties props) {
        this.permits = new Semaphore(props.ingest().maxConcurrentWrites(), true);
        this.waitMillis = props.ingest().acquireTimeout().toMillis();
    }

    public <T> T run(Supplier<T> work) {
        boolean acquired;
        try {
            acquired = permits.tryAcquire(waitMillis, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OverloadedException("interrupted while waiting for a write slot");
        }
        if (!acquired) {
            throw new OverloadedException("CDMS is saturated, retry later");
        }
        try {
            return work.get();
        } finally {
            permits.release();
        }
    }
}
