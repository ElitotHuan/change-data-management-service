package com.cdms.entity.records;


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
     * Trims text (blank becomes null), drops blank units (no units = null) and truncates timestamps to milliseconds.
     * Letter case is kept: CDMS does not know which fields are case-insensitive codes.
     */
    public VietfulProduct normalized() {
        return VietfulProduct.builder()
                .productId(productId)
                .sku(text(sku))
                .partnerSku(text(partnerSku))
                .productName(text(productName))
                .assetType(text(assetType))
                .hasSerial(hasSerial)
                .hasExpiration(hasExpiration)
                .color(text(color))
                .size(text(size))
                .description(text(description))
                .isActive(isActive)
                .units(units)
                .createdAt(millis(createdAt))
                .updatedAt(millis(updatedAt))
                .build();
    }


    public String contentHash() {
        VietfulProduct n = normalized();
        StringBuilder sb = new StringBuilder(256);
        add(sb, n.sku);
        add(sb, n.partnerSku);
        add(sb, n.productName);
        add(sb, n.assetType);
        add(sb, n.hasSerial);
        add(sb, n.hasExpiration);
        add(sb, n.color);
        add(sb, n.size);
        add(sb, n.description);
        add(sb, n.isActive);
        add(sb, n.units);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void add(StringBuilder sb, Object value) {
        if (value instanceof Boolean b) {
            sb.append(b ? '1' : '0');
        } else if (value != null) {
            sb.append(value);
        }
        sb.append('\u001F');
    }

    private static String text(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static Instant millis(Instant i) {
        return i == null ? null : i.truncatedTo(ChronoUnit.MILLIS);
    }


}
