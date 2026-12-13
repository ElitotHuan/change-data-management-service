package com.cdms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "cdms")
public record CdmsProperties(Vietful vietful, Polling polling, Upload upload, Ingest ingest) {

    public record Vietful(String baseUrl, String apiKey, Duration connectTimeout, Duration readTimeout,
                          int maxAttempts, Duration backoff) {
    }

    public record Polling(boolean enabled, Duration interval, Duration initialDelay, int pageSize, Duration overlap) {
    }

    public record Upload(int chunkSize) {
    }

    public record Ingest(int maxConcurrentWrites, Duration acquireTimeout) {
    }
}
