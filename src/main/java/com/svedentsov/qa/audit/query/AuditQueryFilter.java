package com.svedentsov.qa.audit.query;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCategory;
import com.svedentsov.qa.audit.domain.AuditEventCatalog;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditSeverity;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

public record AuditQueryFilter(
        Instant from,
        Instant to,
        List<String> categories,
        List<String> eventTypes,
        List<String> outcomes,
        List<String> severities,
        String actorType,
        String actorId,
        String initiatorType,
        String initiatorId,
        String targetType,
        String targetId,
        UUID projectId,
        String sourceSystem,
        String requestId,
        String correlationId,
        String traceId,
        UUID sessionId,
        UUID taskId,
        UUID runId,
        UUID executionId
) {

    private static final Duration DEFAULT_WINDOW = Duration.ofHours(24);
    private static final Duration MAX_WINDOW = Duration.ofDays(31);
    private static final Pattern MACHINE_CODE = Pattern.compile("[A-Za-z][A-Za-z0-9_.:-]{0,159}");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.:@/-]{0,199}");
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,99}");
    private static final Pattern TRACE_ID = Pattern.compile("[0-9a-fA-F]{32}");
    private static final Set<String> ALLOWED_PARAMETERS = Set.of(
            "from", "to", "category", "eventType", "outcome", "severity",
            "actorType", "actorId", "initiatorType", "initiatorId", "targetType", "targetId",
            "projectId", "sourceSystem", "requestId", "correlationId", "traceId",
            "sessionId", "taskId", "runId", "executionId", "cursor", "limit"
    );

    public AuditQueryFilter {
        if (from == null || to == null || !from.isBefore(to) || Duration.between(from, to).compareTo(MAX_WINDOW) > 0) {
            throw AuditQueryException.invalidFilter();
        }
        categories = immutableSorted(categories);
        eventTypes = immutableSorted(eventTypes);
        outcomes = immutableSorted(outcomes);
        severities = immutableSorted(severities);
    }

    public static AuditQueryFilter parse(Map<String, ? extends Collection<String>> parameters, Instant now) {
        if (parameters == null || now == null || parameters.keySet().stream().anyMatch(key -> !ALLOWED_PARAMETERS.contains(key))) {
            throw AuditQueryException.invalidFilter();
        }
        Instant to = instant(single(parameters, "to"), now);
        Instant from = instant(single(parameters, "from"), to.minus(DEFAULT_WINDOW));
        List<String> categories = enums(values(parameters, "category"), AuditCategory::valueOf);
        List<String> outcomes = enums(values(parameters, "outcome"), AuditOutcome::valueOf);
        List<String> severities = enums(values(parameters, "severity"), AuditSeverity::valueOf);
        List<String> eventTypes = values(parameters, "eventType");
        if (!AuditEventCatalog.eventTypes().containsAll(eventTypes)) {
            throw AuditQueryException.invalidFilter();
        }
        String actorType = enumValue(single(parameters, "actorType"), AuditActorType::valueOf);
        String initiatorType = enumValue(single(parameters, "initiatorType"), AuditActorType::valueOf);
        return new AuditQueryFilter(
                from, to, categories, eventTypes, outcomes, severities,
                actorType, identifier(single(parameters, "actorId")),
                initiatorType, identifier(single(parameters, "initiatorId")),
                machineCode(single(parameters, "targetType")), identifier(single(parameters, "targetId")),
                uuid(single(parameters, "projectId")), machineCode(single(parameters, "sourceSystem")),
                patterned(single(parameters, "requestId"), REQUEST_ID),
                patterned(single(parameters, "correlationId"), REQUEST_ID),
                patterned(single(parameters, "traceId"), TRACE_ID),
                uuid(single(parameters, "sessionId")), uuid(single(parameters, "taskId")),
                uuid(single(parameters, "runId")), uuid(single(parameters, "executionId"))
        );
    }

    public String canonical() {
        return String.join("|",
                "v1", from.toString(), to.toString(),
                String.join(",", categories), String.join(",", eventTypes),
                String.join(",", outcomes), String.join(",", severities),
                nullSafe(actorType), nullSafe(actorId), nullSafe(initiatorType), nullSafe(initiatorId),
                nullSafe(targetType), nullSafe(targetId), nullSafe(projectId), nullSafe(sourceSystem),
                nullSafe(requestId), nullSafe(correlationId), nullSafe(traceId), nullSafe(sessionId),
                nullSafe(taskId), nullSafe(runId), nullSafe(executionId));
    }

    private static String single(Map<String, ? extends Collection<String>> params, String name) {
        List<String> values = values(params, name);
        if (values.size() > 1) {
            throw AuditQueryException.invalidFilter();
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static List<String> values(Map<String, ? extends Collection<String>> params, String name) {
        Collection<String> raw = params.get(name);
        if (raw == null) {
            return List.of();
        }
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (String value : raw) {
            if (value == null || value.isBlank()) {
                throw AuditQueryException.invalidFilter();
            }
            for (String part : value.split(",", -1)) {
                String normalized = part.trim();
                if (normalized.isEmpty()) {
                    throw AuditQueryException.invalidFilter();
                }
                result.add(normalized);
            }
        }
        if (result.size() > 20) {
            throw AuditQueryException.invalidFilter();
        }
        return result.stream().sorted().toList();
    }

    private static Instant instant(String value, Instant fallback) {
        if (value == null) {
            return fallback;
        }
        if (!value.endsWith("Z")) {
            throw AuditQueryException.invalidFilter();
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private static <E extends Enum<E>> List<String> enums(List<String> values, Function<String, E> parser) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            try {
                result.add(parser.apply(value.trim().toUpperCase(Locale.ROOT)).name());
            } catch (RuntimeException exception) {
                throw AuditQueryException.invalidFilter();
            }
        }
        return result.stream().distinct().sorted().toList();
    }

    private static <E extends Enum<E>> String enumValue(String value, Function<String, E> parser) {
        if (value == null) {
            return null;
        }
        try {
            return parser.apply(value.trim().toUpperCase(Locale.ROOT)).name();
        } catch (RuntimeException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private static String identifier(String value) {
        return patterned(value, IDENTIFIER);
    }

    private static String machineCode(String value) {
        return patterned(value, MACHINE_CODE);
    }

    private static String patterned(String value, Pattern pattern) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        if (!pattern.matcher(normalized).matches()) {
            throw AuditQueryException.invalidFilter();
        }
        return normalized;
    }

    private static UUID uuid(String value) {
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw AuditQueryException.invalidFilter();
        }
    }

    private static List<String> immutableSorted(List<String> values) {
        return values == null ? List.of() : values.stream().distinct().sorted(Comparator.naturalOrder()).toList();
    }

    private static String nullSafe(Object value) {
        return value == null ? "" : value.toString();
    }
}
