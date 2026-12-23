package com.cloudarc.core.model;

/**
 * One extracted value in canonical form: ISO dates, plain decimals, ISO currency codes.
 *
 * @param confidence 0..1, or null for a value a person typed
 */
public record FieldValue(String value, Double confidence, Source source) {
    public enum Source { EXTRACTED, MANUAL }

    public static FieldValue extracted(String value, double confidence) {
        return new FieldValue(value, Math.round(confidence * 1000) / 1000.0, Source.EXTRACTED);
    }

    public static FieldValue manual(String value) {
        return new FieldValue(value, null, Source.MANUAL);
    }
}
