package com.cdms.polling;

import com.cdms.config.CdmsProperties;
import com.cdms.config.exception.UpstreamUnavailableException;
import com.cdms.entity.records.ProductPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/** REST client for the Vietful inventory API with timeouts and exponential-backoff retries on transient failures. */
@Component
public class VietfulClient {

    private static final Logger log = LoggerFactory.getLogger(VietfulClient.class);

    private final RestClient http;
    private final CdmsProperties.Vietful cfg;

    public VietfulClient(CdmsProperties props) {
        this.cfg = props.vietful();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) cfg.connectTimeout().toMillis());
        factory.setReadTimeout((int) cfg.readTimeout().toMillis());
        RestClient.Builder builder = RestClient.builder().baseUrl(cfg.baseUrl()).requestFactory(factory);
        if (cfg.apiKey() != null && !cfg.apiKey().isBlank()) {
            builder.defaultHeader("X-API-Key", cfg.apiKey());
        }
        this.http = builder.build();
    }

    /** Products with updatedAt >= updatedFrom ordered by (updatedAt, sku); pass the previous page's cursor to continue. */
    public ProductPage fetchPage(Instant updatedFrom, String cursor, int limit) {
        return withRetry(() -> http.get()
                .uri(uri -> uri.path("/api/v1/products")
                        .queryParam("updatedFrom", updatedFrom.toString())
                        .queryParam("limit", limit)
                        .queryParamIfPresent("cursor", Optional.ofNullable(cursor))
                        .build())
                .retrieve()
                .body(ProductPage.class));
    }

    private <T> T withRetry(Supplier<T> call) {
        long delayMillis = cfg.backoff().toMillis();
        RuntimeException last = null;
        for (int attempt = 1; attempt <= cfg.maxAttempts(); attempt++) {
            try {
                return call.get();
            } catch (ResourceAccessException | HttpServerErrorException | HttpClientErrorException.TooManyRequests e) {
                last = e;
                if (attempt < cfg.maxAttempts()) {
                    long sleep = delayMillis + ThreadLocalRandom.current().nextLong(delayMillis / 2 + 1);
                    log.warn("Vietful call failed (attempt {}/{}): {} - retrying in {} ms",
                            attempt, cfg.maxAttempts(), e.getMessage(), sleep);
                    sleepQuietly(sleep);
                    delayMillis *= 2;
                }
            }
        }
        throw new UpstreamUnavailableException("Vietful unavailable after " + cfg.maxAttempts() + " attempts", last);
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
