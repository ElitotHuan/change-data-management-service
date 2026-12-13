package com.cdms.simulator.vietful;

import com.cdms.simulator.utils.Util;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;
import lombok.With;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@With
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public record VietfulProduct(
        Long productId,
        String sku,
        String partnerSku,
        String productName,
        String assetType,
        boolean hasSerial,
        boolean hasExpiration,
        String color,
        String size,
        String description,
        boolean isActive,
        String[] units,
        Instant createdAt,
        Instant updatedAt
) {




    /**
     * Names of the business fields whose values differ from {@code other}; timestamps are not business data.
     *
     * <p>This is the test oracle of the spike scenario and deliberately does NOT reuse CDMS' fingerprint: it compares
     * field by field the way a consumer would, tolerating only what CDMS normalises on purpose (surrounding
     * whitespace, blank = absent, blank units dropped, no units = absent).
     */
    public List<String> differencesFrom(VietfulProduct other) {
        List<String> d = new ArrayList<>();
        if (!Objects.equals(productId, other.productId)) {
            d.add("productId");
        }
        Util.text(d, "sku", sku, other.sku);
        Util.text(d, "partnerSku", partnerSku, other.partnerSku);
        Util.text(d, "productName", productName, other.productName);
        Util.text(d, "assetType", assetType, other.assetType);
        if (!Objects.equals(hasSerial, other.hasSerial)) {
            d.add("hasSerial");
        }
        if (!Objects.equals(hasExpiration, other.hasExpiration)) {
            d.add("hasExpiration");
        }
        Util.text(d, "color", color, other.color);
        Util.text(d, "size", size, other.size);
        Util.text(d, "description", description, other.description);
        if (!Objects.equals(isActive, other.isActive)) {
            d.add("isActive");
        }
        if (!Arrays.equals(units, other.units)) {
            d.add("units");
        }
        return d;
    }

    public boolean sameBusinessData(VietfulProduct other) {
        return differencesFrom(other).isEmpty();
    }



}
