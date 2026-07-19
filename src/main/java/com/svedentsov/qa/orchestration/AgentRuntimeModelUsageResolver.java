package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Projects runtime/provider telemetry onto durable assistant-message accounting. */
final class AgentRuntimeModelUsageResolver {

    private static final Set<String> PLACEHOLDER_MODELS = Set.of("runtime-estimate", "unknown");
    private static final int MAX_NESTING_DEPTH = 16;

    private AgentRuntimeModelUsageResolver() {
    }

    static ModelUsage resolve(UniversalRequest request, AgentRuntimeResult result) {
        if (result == null) {
            return modelOnly(request);
        }
        UsageAggregate directUsage = directUsage(result.observations());
        UsageAggregate plannerUsage = plannerUsage(result.trace());
        String modelName = preferredModel(request, directUsage.models());

        Long inputTokens = addNullable(plannerUsage.inputTokens(), directUsage.inputTokens());
        Long outputTokens = addNullable(plannerUsage.outputTokens(), directUsage.outputTokens());
        Long totalTokens = addNullable(plannerUsage.totalTokens(), directUsage.totalTokens());
        if (totalTokens == null && (inputTokens != null || outputTokens != null)) {
            totalTokens = safeAdd(valueOrZero(inputTokens), valueOrZero(outputTokens));
        }
        Long durationMs = maxNullable(traceDurationMs(result.trace()), directUsage.durationMs());
        ModelUsage usage = new ModelUsage(
                modelName,
                toInteger(inputTokens),
                toInteger(outputTokens),
                toInteger(totalTokens),
                durationMs
        );
        return isEmpty(usage) ? ModelUsage.empty() : usage;
    }

    private static ModelUsage modelOnly(UniversalRequest request) {
        String modelName = normalizedModel(request == null ? null : request.modelName());
        return modelName == null
                ? ModelUsage.empty()
                : new ModelUsage(modelName, null, null, null, null);
    }

    private static UsageAggregate directUsage(List<AgentRuntimeObservation> observations) {
        UsageAggregate aggregate = new UsageAggregate();
        if (observations == null) {
            return aggregate;
        }
        for (AgentRuntimeObservation observation : observations) {
            if (observation == null || observation.details() == null) {
                continue;
            }
            collectGenerationMaps(
                    observation.details(),
                    aggregate,
                    Collections.newSetFromMap(new IdentityHashMap<>()),
                    0
            );
        }
        return aggregate;
    }

    private static void collectGenerationMaps(
            Object value,
            UsageAggregate aggregate,
            Set<Object> visited,
            int depth
    ) {
        if (value == null || depth > MAX_NESTING_DEPTH || !visited.add(value)) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (isGenerationMap(map)) {
                aggregate.record(map);
            }
            for (Object nested : map.values()) {
                collectGenerationMaps(nested, aggregate, visited, depth + 1);
            }
        } else if (value instanceof Iterable<?> values) {
            for (Object nested : values) {
                collectGenerationMaps(nested, aggregate, visited, depth + 1);
            }
        }
    }

    private static boolean isGenerationMap(Map<?, ?> map) {
        boolean hasTokenMetric = hasAnyKey(
                map,
                "promptTokens", "inputTokens", "completionTokens", "outputTokens", "totalTokens"
        );
        boolean hasModel = normalizedModel(value(map, "modelName")) != null;
        return hasTokenMetric || hasModel && hasAnyKey(map, "durationMs");
    }

    private static UsageAggregate plannerUsage(List<Map<String, Object>> trace) {
        UsageAggregate bestLedger = new UsageAggregate();
        UsageAggregate bestSingle = new UsageAggregate();
        if (trace == null) {
            return bestLedger;
        }
        for (Map<String, Object> item : trace) {
            List<Map<?, ?>> ledgers = new ArrayList<>();
            List<Map<?, ?>> singles = new ArrayList<>();
            collectNamedMaps(
                    item,
                    "providerUsageLedger",
                    ledgers,
                    Collections.newSetFromMap(new IdentityHashMap<>()),
                    0
            );
            collectNamedMaps(
                    item,
                    "providerUsage",
                    singles,
                    Collections.newSetFromMap(new IdentityHashMap<>()),
                    0
            );
            for (Map<?, ?> ledger : ledgers) {
                UsageAggregate candidate = UsageAggregate.fromSingleMap(ledger);
                if (candidate.totalValue() > bestLedger.totalValue()) {
                    bestLedger = candidate;
                }
            }
            for (Map<?, ?> single : singles) {
                UsageAggregate candidate = UsageAggregate.fromSingleMap(single);
                if (candidate.totalValue() > bestSingle.totalValue()) {
                    bestSingle = candidate;
                }
            }
        }
        return bestLedger.hasTokenUsage() ? bestLedger : bestSingle;
    }

    private static void collectNamedMaps(
            Object value,
            String key,
            List<Map<?, ?>> target,
            Set<Object> visited,
            int depth
    ) {
        if (value == null || depth > MAX_NESTING_DEPTH || !visited.add(value)) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            Object named = value(map, key);
            if (named instanceof Map<?, ?> namedMap) {
                target.add(namedMap);
            }
            for (Object nested : map.values()) {
                collectNamedMaps(nested, key, target, visited, depth + 1);
            }
        } else if (value instanceof Iterable<?> values) {
            for (Object nested : values) {
                collectNamedMaps(nested, key, target, visited, depth + 1);
            }
        }
    }

    private static Long traceDurationMs(List<Map<String, Object>> trace) {
        if (trace == null || trace.isEmpty()) {
            return null;
        }
        Instant earliest = null;
        Instant latest = null;
        for (Map<String, Object> item : trace) {
            Instant timestamp = instant(value(item, "timestamp"));
            if (timestamp == null) {
                continue;
            }
            earliest = earliest == null || timestamp.isBefore(earliest) ? timestamp : earliest;
            latest = latest == null || timestamp.isAfter(latest) ? timestamp : latest;
        }
        if (earliest == null || latest == null || latest.isBefore(earliest)) {
            return null;
        }
        return Duration.between(earliest, latest).toMillis();
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value.toString());
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String preferredModel(UniversalRequest request, Set<String> actualModels) {
        String requested = normalizedModel(request == null ? null : request.modelName());
        if (actualModels == null || actualModels.isEmpty()) {
            return requested;
        }
        if (actualModels.size() == 1) {
            return actualModels.iterator().next();
        }
        if (requested != null && actualModels.contains(requested)) {
            return requested;
        }
        return requested != null ? requested : actualModels.iterator().next();
    }

    private static String normalizedModel(Object value) {
        if (value == null) {
            return null;
        }
        String model = value.toString().trim();
        return model.isEmpty() || PLACEHOLDER_MODELS.contains(model.toLowerCase()) ? null : model;
    }

    private static Object value(Map<?, ?> map, String key) {
        return map == null ? null : map.get(key);
    }

    private static boolean hasAnyKey(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            if (map.containsKey(key)) {
                return true;
            }
        }
        return false;
    }

    private static Long nonNegativeLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue() < 0 ? null : number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            long parsed = Long.parseLong(value.toString().trim());
            return parsed < 0 ? null : parsed;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Long firstLong(Map<?, ?> map, String... keys) {
        for (String key : keys) {
            Long found = nonNegativeLong(value(map, key));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static Long addNullable(Long left, Long right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return safeAdd(left, right);
    }

    private static long safeAdd(long left, long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }

    private static long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }

    private static Long maxNullable(Long left, Long right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return Math.max(left, right);
    }

    private static Integer toInteger(Long value) {
        if (value == null) {
            return null;
        }
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : value.intValue();
    }

    private static boolean isEmpty(ModelUsage usage) {
        return usage.modelName() == null
                && usage.inputTokens() == null
                && usage.outputTokens() == null
                && usage.totalTokens() == null
                && usage.durationMs() == null;
    }

    private static final class UsageAggregate {

        private Long inputTokens;
        private Long outputTokens;
        private Long totalTokens;
        private Long durationMs;
        private final Set<String> models = new LinkedHashSet<>();

        static UsageAggregate fromSingleMap(Map<?, ?> map) {
            UsageAggregate aggregate = new UsageAggregate();
            aggregate.record(map);
            return aggregate;
        }

        void record(Map<?, ?> map) {
            Long input = firstLong(map, "promptTokens", "inputTokens");
            Long output = firstLong(map, "completionTokens", "outputTokens");
            Long total = firstLong(map, "totalTokens");
            if (total == null && (input != null || output != null)) {
                total = safeAdd(valueOrZero(input), valueOrZero(output));
            }
            inputTokens = addNullable(inputTokens, input);
            outputTokens = addNullable(outputTokens, output);
            totalTokens = addNullable(totalTokens, total);
            durationMs = addNullable(durationMs, firstLong(map, "durationMs"));
            String model = normalizedModel(value(map, "modelName"));
            if (model != null) {
                models.add(model);
            }
        }

        Long inputTokens() {
            return inputTokens;
        }

        Long outputTokens() {
            return outputTokens;
        }

        Long totalTokens() {
            return totalTokens;
        }

        Long durationMs() {
            return durationMs;
        }

        Set<String> models() {
            return models;
        }

        boolean hasTokenUsage() {
            return inputTokens != null || outputTokens != null || totalTokens != null;
        }

        long totalValue() {
            return totalTokens == null ? 0L : totalTokens;
        }
    }
}
