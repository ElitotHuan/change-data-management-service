package com.cdms.simulator.excel;



import com.cdms.simulator.SimProperties;
import com.cdms.simulator.vietful.VietfulProduct;
import com.cdms.simulator.vietful.VietfulProductService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;


/**
 * The emulated REST-based client of the Excel mechanism: exports a random sample of Vietful's current products to an
 * .xlsx file and uploads it to CDMS, retrying the whole upload on 429 / 5xx / connection errors (re-sending a file is
 * always safe).
 */
@Component
public class ExcelUploadClient {

    private static final int MAX_ATTEMPTS = 8;

    /** An exported file waiting to be uploaded. */
    public record Snapshot(Path file, int rows) {
    }

    public record Outcome(boolean success, int attempts, int rows, int httpStatus, long millis, String detail) {
        public Map<String, Object> asMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", success);
            m.put("attempts", attempts);
            m.put("rows", rows);
            m.put("httpStatus", httpStatus);
            m.put("millis", millis);
            m.put("detail", detail);
            return m;
        }
    }

    private final SimProperties props;
    private final VietfulProductService service;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();

    public ExcelUploadClient(SimProperties props, VietfulProductService service) {
        this.props = props;
        this.service = service;
    }

    /** Writes the current state of up to {@code rows} random products to a temporary file. */
    public Snapshot exportSnapshot(int rows) throws IOException {
        List<VietfulProduct> products = service.sample(rows);
        return new Snapshot(ExcelExporter.write(products), products.size());
    }

    public void discard(Snapshot snapshot) {
        try {
            Files.deleteIfExists(snapshot.file());
        } catch (IOException ignored) {
            // temp file
        }
    }

    /** Export + upload + clean up in one go (used by the manual endpoint). */
    public Outcome uploadSample(int rows) {
        Snapshot snapshot;
        try {
            snapshot = exportSnapshot(rows);
        } catch (IOException e) {
            return new Outcome(false, 0, 0, 0, 0, "could not build the workbook: " + e);
        }
        try {
            return upload(snapshot);
        } finally {
            discard(snapshot);
        }
    }

    public Outcome upload(Snapshot snapshot) {
        long t0 = System.nanoTime();
        long backoff = 300;
        String detail = "";
        int attempts = 0;
        int status = 0;
        while (attempts < MAX_ATTEMPTS) {
            attempts++;
            try {
                String boundary = "----cdms-" + UUID.randomUUID();
                byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"vietful-export.xlsx\"\r\n"
                        + "Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8);
                byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
                HttpRequest request = HttpRequest.newBuilder(URI.create(props.cdms().baseUrl() + "/api/v1/uploads/products"))
                        .timeout(Duration.ofMinutes(5))
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(head),
                                HttpRequest.BodyPublishers.ofFile(snapshot.file()),
                                HttpRequest.BodyPublishers.ofByteArray(tail)))
                        .build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return new Outcome(true, attempts, snapshot.rows(), status, millisSince(t0), abbreviate(response.body()));
                }
                detail = "HTTP " + status + ": " + abbreviate(response.body());
                if (status != 429 && status < 500) {
                    break;                                   // retrying cannot fix a 4xx
                }
            } catch (IOException e) {
                detail = e.toString();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                detail = "interrupted";
                break;
            }
            sleep(backoff);
            backoff = Math.min(backoff * 2, 5_000);
        }
        return new Outcome(false, attempts, snapshot.rows(), status, millisSince(t0), detail);
    }

    private static long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private static String abbreviate(String s) {
        return s == null ? "" : s.substring(0, Math.min(s.length(), 300));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }


}
