package com.svedentsov.qa.pushquality.domain;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Bounded project-scoped operational observation. Resource and content
 * identifiers are intentionally not part of the contract.
 */
public record PushProjectOperationalObservation(
        Kind kind,
        String status,
        String category,
        Long durationMillis
) {

    public static final Duration RETENTION = Duration.ofDays(365);
    private static final Pattern CODE =
            Pattern.compile("^[A-Z][A-Z0-9_]{0,79}$");
    private static final Set<String> QUERY_STATUSES = Set.of(
            "SUCCESS",
            "FAILURE",
            "UNAVAILABLE"
    );

    public PushProjectOperationalObservation {
        Objects.requireNonNull(kind, "kind");
        status = nullableCode(status, "status");
        category = nullableCode(category, "category");
        if (durationMillis != null && durationMillis < 0) {
            throw new IllegalArgumentException(
                    "durationMillis must be non-negative"
            );
        }
        switch (kind) {
            case DASHBOARD_QUERY -> {
                if (!QUERY_STATUSES.contains(status)
                        || category == null
                        || durationMillis == null) {
                    throw new IllegalArgumentException(
                            "Dashboard query observation is incomplete"
                    );
                }
            }
            case DASHBOARD_CACHE, DASHBOARD_STALE,
                    ROW_EVALUATION_CONFLICT -> {
                if (status != null
                        || category == null
                        || durationMillis != null) {
                    throw new IllegalArgumentException(
                            "Categorical observation is invalid"
                    );
                }
            }
        }
    }

    public static PushProjectOperationalObservation dashboardQuery(
            String operation,
            String status,
            Duration duration
    ) {
        Objects.requireNonNull(duration, "duration");
        return new PushProjectOperationalObservation(
                Kind.DASHBOARD_QUERY,
                status,
                operation,
                Math.max(0, duration.toMillis())
        );
    }

    public static PushProjectOperationalObservation category(
            Kind kind,
            String category
    ) {
        return new PushProjectOperationalObservation(
                kind,
                null,
                category,
                null
        );
    }

    private static String nullableCode(String value, String field) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(
                java.util.Locale.ROOT
        );
        if (!CODE.matcher(normalized).matches()) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    public enum Kind {
        DASHBOARD_QUERY,
        DASHBOARD_CACHE,
        DASHBOARD_STALE,
        ROW_EVALUATION_CONFLICT
    }
}
