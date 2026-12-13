package com.cdms.entity.records;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Excel (.xlsx) column contract, reader side. The first row is a header; column order is free, header matching
 * ignores case, spaces and underscores ("Product ID" = product_id = productId).
 *
 * <p>Columns: product_id*, sku*, partner_sku, product_name, asset_type, has_serial, has_expiration, color, size,
 * description, is_active, units, created_at, updated_at (* = required). {@code units} is a list separated by comma,
 * semicolon or pipe. When updated_at is empty the upload time is used. Timestamps must be text: ISO-8601 or
 * "yyyy-MM-dd HH:mm:ss" (UTC).
 */
public final class ProductSheet {

    private ProductSheet() {
    }

    /** "Product_ID " and "productId" both become "productid". */
    public static String normalizeHeader(String header) {
        return header == null ? "" : header.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * Builds a product from one row.
     *
     * @param cells normalised header -> cell text
     * @throws IllegalArgumentException with a user-readable message when the row is invalid
     */
    public static VietfulProduct fromCells(Map<String, String> cells, Instant defaultUpdatedAt) {
        Long productId = integer(cells, "productid");
        if (productId == null) {
            throw new IllegalArgumentException("column 'product_id' is required");
        }
        String sku = required(cells, "sku");
        Instant updatedAt = instant(cells, "updatedat");
        return new VietfulProduct(productId, sku, text(cells, "partnersku"), text(cells, "productname"),
                text(cells, "assettype"), bool(cells, "hasserial"), bool(cells, "hasexpiration"), text(cells, "color"),
                text(cells, "size"), text(cells, "description"), bool(cells, "isactive"), units(cells, "units"),
                instant(cells, "createdat"), updatedAt != null ? updatedAt : defaultUpdatedAt);
    }

    private static String text(Map<String, String> cells, String key) {
        String v = cells.get(key);
        if (v == null) {
            return null;
        }
        String t = v.trim();
        return t.isEmpty() ? null : t;
    }

    private static String required(Map<String, String> cells, String key) {
        String v = text(cells, key);
        if (v == null) {
            throw new IllegalArgumentException("column '" + key + "' is required");
        }
        return v;
    }

    /** Accepts "1001", "1,001" and "1001.0" (what a numeric Excel cell may look like). */
    private static Long integer(Map<String, String> cells, String key) {
        String v = text(cells, key);
        if (v == null) {
            return null;
        }
        String cleaned = v.replace(",", "").replace(" ", "");
        try {
            return Long.valueOf(cleaned);
        } catch (NumberFormatException ignored) {
            // maybe "1001.0"
        }
        try {
            return new BigDecimal(cleaned).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("column '" + key + "': '" + v + "' is not a long");
        }
    }

    private static String[] units(Map<String, String> cells, String key) {
        String v = text(cells, key);
        if (v == null) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (String part : v.split("[,;|]")) {
            String t = part.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out.isEmpty() ? null : out.toArray(String[]::new);
    }

    private static Boolean bool(Map<String, String> cells, String key) {
        String v = text(cells, key);
        if (v == null) {
            return null;
        }
        String t = v.toLowerCase(Locale.ROOT);
        if (t.equals("true") || t.equals("1") || t.equals("yes") || t.equals("y")) {
            return Boolean.TRUE;
        }
        if (t.equals("false") || t.equals("0") || t.equals("no") || t.equals("n")) {
            return Boolean.FALSE;
        }
        throw new IllegalArgumentException("column '" + key + "': '" + v + "' is not a boolean");
    }

    private static Instant instant(Map<String, String> cells, String key) {
        String v = text(cells, key);
        if (v == null) {
            return null;
        }
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next format
        }
        try {
            return LocalDateTime.parse(v.replace(' ', 'T')).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("column '" + key + "': '" + v
                    + "' is not a timestamp (use ISO-8601, e.g. 2026-12-09T10:15:30.123Z)");
        }
    }
}
