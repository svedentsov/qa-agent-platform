package com.svedentsov.qa.orchestration.runtime.admission;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Immutable deployment policy. Limits are keyed only by low-cardinality work class. */
record RuntimeAdmissionLimits(
        Duration leaseDuration,
        Map<RuntimeWorkClass, Integer> globalLimits,
        Map<RuntimeWorkClass, Integer> scopedLimits
) {
    public static final Duration MIN_LEASE_DURATION = Duration.ofSeconds(1);
    public static final Duration MAX_LEASE_DURATION = Duration.ofHours(1);
    public static final int MAX_CAPACITY_LIMIT = 100_000;

    private static final RuntimeWorkClass[] ADMITTED_CLASSES = {
            RuntimeWorkClass.INTERACTIVE,
            RuntimeWorkClass.CHILD,
            RuntimeWorkClass.BACKGROUND,
            RuntimeWorkClass.MAINTENANCE,
            RuntimeWorkClass.SYSTEM
    };

    public RuntimeAdmissionLimits {
        leaseDuration = Objects.requireNonNull(leaseDuration, "leaseDuration");
        if (leaseDuration.compareTo(MIN_LEASE_DURATION) < 0
                || leaseDuration.compareTo(MAX_LEASE_DURATION) > 0) {
            throw new IllegalArgumentException(
                    "leaseDuration must be between " + MIN_LEASE_DURATION + " and " + MAX_LEASE_DURATION);
        }
        globalLimits = validated(globalLimits, "globalLimits");
        scopedLimits = validated(scopedLimits, "scopedLimits");
    }

    public static RuntimeAdmissionLimits uniform(Duration leaseDuration, int globalLimit, int scopedLimit) {
        EnumMap<RuntimeWorkClass, Integer> global = new EnumMap<>(RuntimeWorkClass.class);
        EnumMap<RuntimeWorkClass, Integer> scoped = new EnumMap<>(RuntimeWorkClass.class);
        for (RuntimeWorkClass workClass : ADMITTED_CLASSES) {
            global.put(workClass, globalLimit);
            scoped.put(workClass, scopedLimit);
        }
        return new RuntimeAdmissionLimits(leaseDuration, global, scoped);
    }

    public int globalLimit(RuntimeWorkClass workClass) {
        return required(globalLimits, workClass, "global");
    }

    public int scopedLimit(RuntimeWorkClass workClass) {
        return required(scopedLimits, workClass, "scoped");
    }

    private static Map<RuntimeWorkClass, Integer> validated(
            Map<RuntimeWorkClass, Integer> source,
            String name
    ) {
        Objects.requireNonNull(source, name);
        EnumMap<RuntimeWorkClass, Integer> result = new EnumMap<>(RuntimeWorkClass.class);
        result.putAll(source);
        for (RuntimeWorkClass workClass : ADMITTED_CLASSES) {
            Integer limit = result.get(workClass);
            if (limit == null || limit < 1 || limit > MAX_CAPACITY_LIMIT) {
                throw new IllegalArgumentException(
                        name + " requires a limit between 1 and " + MAX_CAPACITY_LIMIT + " for " + workClass);
            }
        }
        return Map.copyOf(result);
    }

    private static int required(Map<RuntimeWorkClass, Integer> limits, RuntimeWorkClass workClass, String kind) {
        Integer limit = limits.get(Objects.requireNonNull(workClass, "workClass"));
        if (limit == null) {
            throw new IllegalArgumentException(kind + " capacity is not defined for " + workClass);
        }
        return limit;
    }
}
