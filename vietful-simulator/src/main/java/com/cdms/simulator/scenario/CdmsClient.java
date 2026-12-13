package com.cdms.simulator.scenario;

import com.cdms.simulator.SimProperties;
import com.cdms.simulator.vietful.VietfulProduct;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
public class CdmsClient {
    private final SimProperties props;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(2)).build();

    public CdmsClient(SimProperties props, ObjectMapper mapper) {
        this.props = props;
        this.mapper = mapper;
    }

    /** Runs one polling cycle in CDMS and returns its outcome (status OK / FAILED / SKIPPED_ALREADY_RUNNING). */
    public JsonNode triggerPoll() throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri("/api/v1/admin/poll")).timeout(Duration.ofMinutes(5))
                .POST(HttpRequest.BodyPublishers.noBody()));
    }

    public JsonNode integrity() throws IOException, InterruptedException {
        return get("/api/v1/admin/integrity");
    }

    public JsonNode status() throws IOException, InterruptedException {
        return get("/api/v1/admin/status");
    }

    /** productId -> the current version of every product stored in CDMS, read through CDMS' query API. */
    public Map<Long, VietfulProduct> currentProducts() throws IOException, InterruptedException {
        Map<Long, VietfulProduct> out = new HashMap<>();
        Long after = null;
        while (true) {
            JsonNode page = get("/api/v1/products?limit=1000" + (after == null ? "" : "&afterProductId=" + after));
            if (!page.isArray() || page.isEmpty()) {
                break;
            }
            for (JsonNode n : page) {
                VietfulProduct p = mapper.treeToValue(n.get("data"), VietfulProduct.class);
                out.put(p.productId(), p);
                after = p.productId();
            }
            if (page.size() < 1000) {
                break;
            }
        }
        return out;
    }

    private JsonNode get(String path) throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(60)).GET());
    }

    private JsonNode send(HttpRequest.Builder request) throws IOException, InterruptedException {
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IOException("CDMS answered HTTP " + response.statusCode());
        }
        return mapper.readTree(response.body());
    }

    private URI uri(String path) {
        return URI.create(props.cdms().baseUrl() + path);
    }

}

