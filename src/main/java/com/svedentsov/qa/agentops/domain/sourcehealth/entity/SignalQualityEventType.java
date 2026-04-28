package com.svedentsov.qa.agentops.domain.sourcehealth.entity;

import java.util.Locale;

public enum SignalQualityEventType {
    BROKEN_PIPELINE("broken_pipeline"),
    UNMAPPED_SIGNAL("unmapped_signal"),
    STALE_SIGNAL("stale_signal"),
    SCHEMA_MISMATCH("schema_mismatch"),
    MISSING_RATE_SPIKE("missing_rate_spike"),
    FRESHNESS_DEGRADATION("freshness_degradation"),
    SOURCE_SYNC_FAILED("source_sync_failed"),
    QUALITY_EVENT("quality_event");

    private final String code;

    SignalQualityEventType(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static SignalQualityEventType from(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (normalized.contains("pipeline")) {
            return BROKEN_PIPELINE;
        }
        if (normalized.contains("sync_failed")) {
            return SOURCE_SYNC_FAILED;
        }
        if (normalized.contains("unmapped")) {
            return UNMAPPED_SIGNAL;
        }
        if (normalized.contains("stale")) {
            return STALE_SIGNAL;
        }
        if (normalized.contains("schema")) {
            return SCHEMA_MISMATCH;
        }
        if (normalized.contains("missing")) {
            return MISSING_RATE_SPIKE;
        }
        if (normalized.contains("freshness")) {
            return FRESHNESS_DEGRADATION;
        }
        return QUALITY_EVENT;
    }
}
