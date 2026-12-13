package com.cdms.simulator.utils;

import com.cdms.simulator.vietful.VietfulProduct;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@UtilityClass
public class Util {

    public String[] decode(String cursor) {
        String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
        int bar = raw.indexOf('|');
        if (bar < 0) {
            throw new IllegalArgumentException("invalid cursor");
        }
        return new String[] {raw.substring(0, bar), raw.substring(bar + 1)};
    }

    public long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    public String abbreviate(String s) {
        return s == null ? "" : s.substring(0, Math.min(s.length(), 300));
    }

    public void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void add(StringBuilder sb, Object value) {
        if (value instanceof Boolean b) {
            sb.append(b ? '1' : '0');
        } else if (value != null) {
            sb.append(value);
        }
        sb.append('\u001F');
    }

    public void addArray(StringBuilder sb, String[] values) {
        if (values != null) {
            for (int i = 0; i < values.length; i++) {
                if (i > 0) {
                    sb.append('\u001E');
                }
                if (values[i] != null) {
                    sb.append(values[i]);
                }
            }
        }
        sb.append('\u001F');
    }


    public String text(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    public void text(List<String> diffs, String field, String a, String b) {
        if (!Objects.equals(trimToNull(a), trimToNull(b))) {
            diffs.add(field);
        }
    }

    public String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    public String upper(String s) {
        String t = text(s);
        return t == null ? null : t.toUpperCase(Locale.ROOT);
    }

    public Instant millis(Instant i) {
        return i == null ? null : i.truncatedTo(ChronoUnit.MILLIS);
    }

    public List<String> cleanUnits(List<String> in) {
        if (in == null) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (String u : in) {
            String t = trimToNull(u);
            if (t != null) {
                out.add(t);
            }
        }
        return out.isEmpty() ? null : out;
    }
}
