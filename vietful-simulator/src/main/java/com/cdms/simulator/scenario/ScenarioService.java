package com.cdms.simulator.scenario;

import com.cdms.simulator.excel.ExcelUploadClient;
import com.cdms.simulator.vietful.DataGenerator;
import com.cdms.simulator.vietful.VietfulProduct;
import com.cdms.simulator.vietful.VietfulProductService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;

/**
 * The spike / concurrency test. All data changes are made in the emulated Vietful database (the ground truth) and
 * reach CDMS through the two mechanisms at the same time:
 * <ul>
 *   <li>polling - CDMS' own schedule plus extra poll triggers during the run,</li>
 *   <li>Excel - overlapping uploads of random snapshots; every snapshot is exported at one moment and uploaded
 *       later (so files arrive after newer data), and some files are uploaded twice at the same time.</li>
 * </ul>
 * Phases: seed, load (a steady stream of changes + a spike of changes in parallel + uploads + polls), reconcile,
 * verify. The verdict compares CDMS with the ground truth field by field and runs CDMS' own integrity checks.
 */
@Service
public class ScenarioService {


    public record SpikeRequest(Integer seedProducts, Integer steadyRatePerSec, Integer steadySeconds,
                               Integer spikeEvents, Integer spikeConcurrency, Integer spikeDelaySeconds,
                               Integer excelUploads, Integer excelRows, Integer lateUploadMaxSeconds,
                               Double duplicateUploadRate) {

        SpikeRequest resolved() {
            return new SpikeRequest(orInt(seedProducts, 2000), orInt(steadyRatePerSec, 30), orInt(steadySeconds, 30),
                    orInt(spikeEvents, 6000), orInt(spikeConcurrency, 64), orInt(spikeDelaySeconds, 8),
                    orInt(excelUploads, 4), orInt(excelRows, 1500), orInt(lateUploadMaxSeconds, 8),
                    orDouble(duplicateUploadRate, 0.5));
        }

        private static int orInt(Integer v, int d) {
            return v == null ? d : v;
        }

        private static double orDouble(Double v, double d) {
            return v == null ? d : v;
        }
    }

    public record RunView(String id, String status, Instant startedAt, Instant finishedAt, List<String> timeline,
                          Map<String, Object> report, String error) {
    }

    private static final class Run {
        private final String id = UUID.randomUUID().toString().substring(0, 8);
        private final Instant startedAt = Instant.now();
        private final List<String> timeline = Collections.synchronizedList(new ArrayList<>());
        private volatile String status = "RUNNING";
        private volatile Instant finishedAt;
        private volatile String error;
        private volatile Map<String, Object> report;

        void note(String message) {
            timeline.add(Instant.now() + "  " + message);
            log.info("[scenario {}] {}", id, message);
        }

        RunView view() {
            List<String> copy;
            synchronized (timeline) {
                copy = new ArrayList<>(timeline);
            }
            return new RunView(id, status, startedAt, finishedAt, copy, report, error);
        }
    }

    private static final class Counters {
        final LongAdder creates = new LongAdder();
        final LongAdder updates = new LongAdder();
        final LongAdder touches = new LongAdder();
        final LongAdder errors = new LongAdder();

        Map<String, Object> asMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("created", creates.sum());
            m.put("updated", updates.sum());
            m.put("touchedWithoutChange", touches.sum());
            m.put("errors", errors.sum());
            return m;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(ScenarioService.class);
    private static final double NEW_PRODUCT_RATE = 0.05;
    private static final double TOUCH_RATE = 0.10;

    private final VietfulProductService service;
    private final DataGenerator generator;
    private final ExcelUploadClient excel;
    private final CdmsClient cdms;
    private final ObjectMapper mapper;
    private final CopyOnWriteArrayList<Long> productIds = new CopyOnWriteArrayList<>();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Map<String, Run> runs = new ConcurrentHashMap<>();

    public ScenarioService(VietfulProductService service, DataGenerator generator, ExcelUploadClient excel, CdmsClient cdms,
                           ObjectMapper mapper) {
        this.service = service;
        this.generator = generator;
        this.excel = excel;
        this.cdms = cdms;
        this.mapper = mapper;
    }

    /**
     * Starts the spike scenario in the background and returns its id; poll {@link #get(String)} for the report.
     */
    public String start(SpikeRequest request) {
        if (!busy.compareAndSet(false, true)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "a scenario is already running");
        }
        Run run = new Run();
        runs.put(run.id, run);
        SpikeRequest q = (request == null ? new SpikeRequest(null, null, null, null, null, null, null, null, null,
                null) : request).resolved();
        Thread.ofVirtual().name("scenario-" + run.id).start(() -> {
            try {
                execute(run, q);
            } catch (Throwable t) {
                run.error = t.toString();
                run.status = "FAILED";
                log.error("Scenario {} crashed", run.id, t);
            } finally {
                run.finishedAt = Instant.now();
                busy.set(false);
            }
        });
        return run.id;
    }

    public RunView get(String id) {
        Run run = runs.get(id);
        if (run == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "unknown scenario " + id);
        }
        return run.view();
    }

    /**
     * Makes sure the Vietful database holds at least {@code target} products.
     */
    public int seedTo(int target) {
        refreshIds();
        while (productIds.size() < target) {
            createProduct();
        }
        return productIds.size();
    }

    /**
     * Applies {@code count} random changes (new products, updates, no-op touches) sequentially.
     */
    public Map<String, Object> mutate(int count, double touchRate) {
        refreshIds();
        Counters c = new Counters();
        for (int i = 0; i < count; i++) {
            mutateOnce(c, touchRate);
        }
        return c.asMap();
    }

    private void execute(Run run, SpikeRequest q) throws Exception {
        long t0 = System.nanoTime();
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("request", q);

        run.note("seeding the Vietful database up to " + q.seedProducts() + " products");
        seedTo(q.seedProducts());

        Counters counters = new Counters();
        List<Map<String, Object>> uploads = Collections.synchronizedList(new ArrayList<>());
        LongAdder pollsOk = new LongAdder();
        LongAdder pollsFailed = new LongAdder();
        AtomicBoolean loadRunning = new AtomicBoolean(true);
        long[] spikeMillis = new long[1];

        run.note("load phase: steady " + q.steadyRatePerSec() + " changes/s for " + q.steadySeconds() + " s, a spike of "
                + q.spikeEvents() + " changes after " + q.spikeDelaySeconds() + " s, " + q.excelUploads()
                + " Excel snapshots of " + q.excelRows() + " rows uploaded up to " + q.lateUploadMaxSeconds()
                + " s late (" + q.duplicateUploadRate() + " of them twice at once), a poll every 2 s");
        try (ExecutorService exec = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> load = new ArrayList<>();
            load.add(exec.submit(() -> {
                steady(q, counters);
                return null;
            }));
            load.add(exec.submit(() -> {
                Thread.sleep(q.spikeDelaySeconds() * 1000L);
                run.note("SPIKE start: " + q.spikeEvents() + " changes, concurrency " + q.spikeConcurrency());
                long s = System.nanoTime();
                spike(q, counters, exec);
                spikeMillis[0] = (System.nanoTime() - s) / 1_000_000;
                run.note("SPIKE done in " + spikeMillis[0] + " ms");
                return null;
            }));
            for (int i = 0; i < q.excelUploads(); i++) {
                long startDelay = 2_000L + i * 3_000L;
                load.add(exec.submit(() -> {
                    Thread.sleep(startDelay);
                    lateUpload(run, q, exec, uploads);
                    return null;
                }));
            }
            Future<?> pollLoop = exec.submit(() -> {
                while (loadRunning.get()) {
                    try {
                        String status = cdms.triggerPoll().path("status").asText();
                        if ("OK".equals(status)) {
                            pollsOk.increment();
                        } else if (!status.startsWith("SKIPPED")) {
                            pollsFailed.increment();
                        }
                    } catch (IOException e) {
                        pollsFailed.increment();
                    }
                    Thread.sleep(2_000);
                }
                return null;
            });
            for (Future<?> f : load) {
                f.get();
            }
            loadRunning.set(false);
            pollLoop.get();
        }

        run.note("load finished; reconciling with a final poll");
        JsonNode lastPoll = reconcile(run);
        boolean pollOk = lastPoll != null && "OK".equals(lastPoll.path("status").asText());

        run.note("verifying CDMS against the Vietful database");
        Map<String, Object> verification = verify();
        JsonNode integrity = cdms.integrity();
        JsonNode status = cdms.status();

        boolean allUploadsOk = uploads.stream().allMatch(u -> Boolean.TRUE.equals(u.get("success")));
        boolean passed = pollOk && allUploadsOk && counters.errors.sum() == 0
                && Boolean.TRUE.equals(verification.get("converged")) && integrity.path("ok").asBoolean(false);

        report.put("passed", passed);
        report.put("elapsedSeconds", Math.round((System.nanoTime() - t0) / 1e8) / 10.0);
        report.put("mutationsInVietful", counters.asMap());
        report.put("spike", Map.of("events", q.spikeEvents(), "concurrency", q.spikeConcurrency(), "millis",
                spikeMillis[0], "eventsPerSecond",
                spikeMillis[0] == 0 ? 0 : Math.round(q.spikeEvents() * 1000.0 / spikeMillis[0])));
        report.put("excelUploads", new ArrayList<>(uploads));
        report.put("pollTriggers", Map.of("ok", pollsOk.sum(), "failed", pollsFailed.sum()));
        report.put("verification", verification);
        report.put("cdmsIntegrity", mapper.convertValue(integrity, Map.class));
        report.put("cdmsChangeCounters", mapper.convertValue(status.path("changeCounters"), Map.class));
        run.report = report;
        run.status = passed ? "PASSED" : "FAILED";
        run.note("scenario " + run.status);
    }

    /**
     * A snapshot is exported NOW and uploaded after a random delay: by then the data has moved on, so the file is
     * partly stale. Some files are uploaded twice at the same moment (a client that retried while the first try was
     * still running).
     */
    private void lateUpload(Run run, SpikeRequest q, ExecutorService exec, List<Map<String, Object>> uploads)
            throws Exception {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        ExcelUploadClient.Snapshot snapshot = excel.exportSnapshot(q.excelRows());
        try {
            Thread.sleep(rnd.nextLong(0, q.lateUploadMaxSeconds() * 1000L + 1));
            Callable<ExcelUploadClient.Outcome> secondTry = () -> excel.upload(snapshot);
            Future<ExcelUploadClient.Outcome> twin = rnd.nextDouble() < q.duplicateUploadRate() ? exec.submit(secondTry) : null;
            ExcelUploadClient.Outcome first = excel.upload(snapshot);
            uploads.add(first.asMap());
            if (twin != null) {
                uploads.add(twin.get().asMap());
            }
            run.note("Excel upload" + (twin != null ? " (twice at once)" : "") + ": " + first.asMap());
        } finally {
            excel.discard(snapshot);
        }
    }

    /**
     * CDMS must hold exactly the current Vietful state: same products, same business data, nothing extra.
     */
    private Map<String, Object> verify() throws IOException, InterruptedException {
        Map<Long, VietfulProduct> expected = new HashMap<>();
        for (VietfulProduct p : service.findAll()) {
            expected.put(p.productId(), p);
        }
        Map<Long, VietfulProduct> actual = cdms.currentProducts();
        int missing = 0;
        int different = 0;
        int extra = 0;
        List<String> examples = new ArrayList<>();
        for (Map.Entry<Long, VietfulProduct> e : expected.entrySet()) {
            VietfulProduct got = actual.get(e.getKey());
            if (got == null) {
                missing++;
                addExample(examples, "missing in CDMS: product " + e.getKey());
            } else {
                List<String> fields = e.getValue().differencesFrom(got);
                if (!fields.isEmpty()) {
                    different++;
                    addExample(examples, "different content: product " + e.getKey() + " " + fields);
                }
            }
        }
        for (Long id : actual.keySet()) {
            if (!expected.containsKey(id)) {
                extra++;
                addExample(examples, "not in Vietful: product " + id);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("converged", missing == 0 && different == 0 && extra == 0);
        out.put("vietfulProducts", expected.size());
        out.put("cdmsProducts", actual.size());
        out.put("missingInCdms", missing);
        out.put("differentContent", different);
        out.put("extraInCdms", extra);
        out.put("examples", examples);
        return out;
    }

    private static void addExample(List<String> examples, String text) {
        if (examples.size() < 10) {
            examples.add(text);
        }
    }

    /**
     * Polls until CDMS reports a clean cycle (it may still be recovering from an outage injected by the operator).
     */
    private JsonNode reconcile(Run run) throws InterruptedException {
        JsonNode last = null;
        for (int attempt = 1; attempt <= 40; attempt++) {
            try {
                last = cdms.triggerPoll();
                if ("OK".equals(last.path("status").asText())) {
                    return last;
                }
            } catch (IOException e) {
                run.note("final poll attempt " + attempt + " failed: " + e.getMessage());
            }
            Thread.sleep(3_000);
        }
        return last;
    }

    private void steady(SpikeRequest q, Counters counters) throws InterruptedException {
        long end = System.currentTimeMillis() + q.steadySeconds() * 1000L;
        long pause = Math.max(1, 1000L / Math.max(1, q.steadyRatePerSec()));
        while (System.currentTimeMillis() < end) {
            mutateOnce(counters, TOUCH_RATE);
            Thread.sleep(pause);
        }
    }

    private void spike(SpikeRequest q, Counters counters, ExecutorService exec) throws InterruptedException {
        Semaphore permits = new Semaphore(q.spikeConcurrency());
        CountDownLatch done = new CountDownLatch(q.spikeEvents());
        for (int i = 0; i < q.spikeEvents(); i++) {
            permits.acquire();
            exec.execute(() -> {
                try {
                    mutateOnce(counters, TOUCH_RATE);
                } finally {
                    permits.release();
                    done.countDown();
                }
            });
        }
        done.await();
    }

    private void mutateOnce(Counters c, double touchRate) {
        try {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            double dice = rnd.nextDouble();
            if (productIds.isEmpty() || dice < NEW_PRODUCT_RATE) {
                createProduct();
                c.creates.increment();
                return;
            }
            Long id = productIds.get(rnd.nextInt(productIds.size()));
            if (dice < NEW_PRODUCT_RATE + touchRate) {
                if (service.touch(id).isPresent()) {
                    c.touches.increment();
                }
            } else {
                Optional<VietfulProduct> current = service.find(id);
                if (current.isPresent() && service.update(id, generator.mutate(current.get())).isPresent()) {
                    c.updates.increment();
                }
            }
        } catch (RuntimeException e) {
            c.errors.increment();
            log.warn("Change in Vietful failed: {}", e.toString());
        }
    }

    private void createProduct() {
        Long id = service.nextProductId();
        service.create(generator.newProduct(id));
        productIds.add(id);
    }

    private void refreshIds() {
        productIds.clear();
        productIds.addAll(service.allIds());
    }
}
