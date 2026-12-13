package com.cdms.simulator;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "sim")
public record SimProperties(Cdms cdms) {
    public record Cdms(String baseUrl) {
    }
}
