package com.cdms.polling;

import com.cdms.config.CdmsProperties;

import com.cdms.config.constant.Source;
import com.cdms.entity.records.ApplySummary;
import com.cdms.entity.records.ProductPage;
import com.cdms.entity.records.VietfulProduct;
import com.cdms.service.ChangeApplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Mechanism 1: pull. Runs on a fixed delay and walks Vietful's product list from the last checkpoint.
 *
 * <p>Crash safety: every page is applied together with its checkpoint in one transaction. A crash (or an outage of
 * Vietful or the database) between pages just means the next run resumes from the last committed watermark minus an
 * overlap window; whatever is re-read is recognised as duplicate and costs nothing.
 */
@Component
public class ProductPoller {

    public static final String SOURCE = "vietful-products";
    private static final Logger log = LoggerFactory.getLogger(ProductPoller.class);
    private static final int MAX_PAGES_PER_RUN = 10_000;

    public record PollOutcome(String trigger, String status, Instant startedAt, long durationMs, int pages,
                              ApplySummary summary, String error) {
    }

    private final VietfulClient vietful;
    private final ChangeApplier applier;
    private final CheckpointStore checkpoints;
    private final CdmsProperties props;
    private final ThreadPoolTaskScheduler scheduler;
    private final ReentrantLock running = new ReentrantLock();
    private final AtomicReference<PollOutcome> last = new AtomicReference<>();

    public ProductPoller(VietfulClient vietful, ChangeApplier applier, CheckpointStore checkpoints,
                         CdmsProperties props, ThreadPoolTaskScheduler scheduler) {
        this.vietful = vietful;
        this.applier = applier;
        this.checkpoints = checkpoints;
        this.props = props;
        this.scheduler = scheduler;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startSchedule() {
        CdmsProperties.Polling polling = props.polling();
        if (!polling.enabled()) {
            log.info("Polling is disabled (cdms.polling.enabled=false)");
            return;
        }
        scheduler.scheduleWithFixedDelay(() -> pollOnce("schedule"), Instant.now().plus(polling.initialDelay()),
                polling.interval());
        log.info("Polling {} every {} (page size {}, overlap {})", props.vietful().baseUrl(), polling.interval(),
                polling.pageSize(), polling.overlap());
    }

    public PollOutcome lastOutcome() {
        return last.get();
    }

    /** Runs one polling cycle now. Returns immediately with SKIPPED_ALREADY_RUNNING if a cycle is in progress. */
    public PollOutcome pollOnce(String trigger) {
        if (!running.tryLock()) {
            return new PollOutcome(trigger, "SKIPPED_ALREADY_RUNNING", Instant.now(), 0, 0, ApplySummary.EMPTY, null);
        }
        try {
            return doPoll(trigger);
        } finally {
            running.unlock();
        }
    }

    private PollOutcome doPoll(String trigger) {
        Instant startedAt = Instant.now();
        long t0 = System.nanoTime();
        int pages = 0;
        ApplySummary total = ApplySummary.EMPTY;
        try {
            Instant watermark = checkpoints.find(SOURCE).map(CheckpointStore.Checkpoint::watermark).orElse(Instant.EPOCH);
            Instant from = watermark.minus(props.polling().overlap());
            if (from.isBefore(Instant.EPOCH)) {
                from = Instant.EPOCH;
            }
            Instant maxSeen = watermark;
            Instant sanityLimit = startedAt.plus(Duration.ofMinutes(5));   // ignore absurd future timestamps
            String cursor = null;
            do {
                ProductPage page = vietful.fetchPage(from, cursor, props.polling().pageSize());
                List<VietfulProduct> items = page == null || page.items() == null ? List.of() : page.items();
                for (VietfulProduct p : items) {
                    Instant ts = p.updatedAt();
                    if (ts != null && ts.isAfter(maxSeen) && ts.isBefore(sanityLimit)) {
                        maxSeen = ts;
                    }
                }
                if (!items.isEmpty()) {
                    Instant newWatermark = maxSeen;
                    total = total.plus(applier.apply(items, Source.POLL, startedAt,
                            () -> checkpoints.advance(SOURCE, newWatermark)));
                }
                pages++;
                cursor = page == null ? null : page.nextCursor();
            } while (cursor != null && !cursor.isBlank() && pages < MAX_PAGES_PER_RUN);
            checkpoints.markRun(SOURCE, true, null);
            return remember(new PollOutcome(trigger, "OK", startedAt, elapsedMillis(t0), pages, total, null));
        } catch (RuntimeException e) {
            log.warn("Poll ({}) failed after {} page(s): {}", trigger, pages, e.toString());
            markFailedQuietly(e);
            return remember(new PollOutcome(trigger, "FAILED", startedAt, elapsedMillis(t0), pages, total,
                    e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    private void markFailedQuietly(RuntimeException cause) {
        try {
            checkpoints.markRun(SOURCE, false, cause.getClass().getSimpleName() + ": " + cause.getMessage());
        } catch (RuntimeException ignored) {
            // the database may be what failed; the next cycle will record its own status
        }
    }

    private PollOutcome remember(PollOutcome outcome) {
        last.set(outcome);
        return outcome;
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
