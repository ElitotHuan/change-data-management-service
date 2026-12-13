package com.cdms.simulator.scenario;

import com.cdms.simulator.excel.ExcelUploadClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Control surface of the emulator: run the spike test, or poke the system by hand. */
@RestController
@RequestMapping("/sim")
public class ScenarioController {

    private final ScenarioService scenarios;
    private final ExcelUploadClient excel;

    public ScenarioController(ScenarioService scenarios, ExcelUploadClient excel) {
        this.scenarios = scenarios;
        this.excel = excel;
    }

    /** Body is optional; every field has a default. Returns 202 with the scenario id. */
    @PostMapping("/scenarios/spike")
    public ResponseEntity<Map<String, Object>> startSpike(@RequestBody(required = false) ScenarioService.SpikeRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", scenarios.start(request));
        return ResponseEntity.accepted().body(body);
    }

    @GetMapping("/scenarios/{id}")
    public ScenarioService.RunView scenario(@PathVariable String id) {
        return scenarios.get(id);
    }

    @PostMapping("/seed")
    public Map<String, Object> seed(@RequestParam(defaultValue = "1000") int count) {
        return Map.of("products", scenarios.seedTo(count));
    }

    @PostMapping("/mutate")
    public Map<String, Object> mutate(@RequestParam(defaultValue = "100") int count,
                                      @RequestParam(defaultValue = "0.1") double touchRate) {
        return scenarios.mutate(count, touchRate);
    }

    /** Exports a random snapshot of Vietful to .xlsx and uploads it to CDMS. */
    @PostMapping("/excel-upload")
    public ExcelUploadClient.Outcome excelUpload(@RequestParam(defaultValue = "1000") int rows) throws IOException {
        return excel.uploadSample(rows);
    }
}
