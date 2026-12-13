package com.cdms.controller;


import com.cdms.config.CdmsProperties;
import com.cdms.polling.CheckpointStore;
import com.cdms.polling.ProductPoller;
import com.cdms.service.IntegrityChecker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/** Operations endpoints: trigger a poll, look at progress and counters, check the data invariants. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final ProductPoller poller;
    private final CheckpointStore checkpoints;
    private final IntegrityChecker integrity;
    private final MeterRegistry meters;
    private final CdmsProperties props;

    public AdminController(ProductPoller poller, CheckpointStore checkpoints, IntegrityChecker integrity,
                           MeterRegistry meters, CdmsProperties props) {
        this.poller = poller;
        this.checkpoints = checkpoints;
        this.integrity = integrity;
        this.meters = meters;
        this.props = props;
    }

    /** Runs one polling cycle synchronously (the scheduled cycles keep running independently). */
    @PostMapping("/poll")
    public ProductPoller.PollOutcome poll() {
        return poller.pollOnce("manual");
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pollingEnabled", props.polling().enabled());
        out.put("pollingInterval", props.polling().interval().toString());
        out.put("lastPoll", poller.lastOutcome());
        out.put("checkpoint", checkpoints.find(ProductPoller.SOURCE).orElse(null));
        out.put("changeCounters", counters());
        return out;
    }

    /** All counters must be zero (ok=true) at any moment, including during a spike. */
    @GetMapping("/integrity")
    public IntegrityChecker.Report integrity() {
        return integrity.check();
    }

    private Map<String, Double> counters() {
        Map<String, Double> out = new TreeMap<>();
        for (Counter c : meters.find("cdms.changes").counters()) {
            out.put(c.getId().getTag("source") + "." + c.getId().getTag("outcome"), c.count());
        }
        return out;
    }
}
