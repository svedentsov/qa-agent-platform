package com.svedentsov.qa.orchestration.runtime.resilience;

import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityDefinition;
import com.svedentsov.qa.orchestration.runtime.capability.spi.AgentRuntimeCapabilityRegistry;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Exact policy index and startup safety gate.
 *
 * <p>Core runtime decisions use stable decision identifiers. A typed extension must have an
 * exact policy keyed by its definition name; a decision-family policy is never silently used
 * for an extension.</p>
 */
@Component
final class CapabilityResiliencePolicyRegistry {

    static final int MAX_BINDINGS = 256;
    private static final Duration MIN_TIMEOUT = Duration.ofMillis(10);
    private static final Duration MAX_TIMEOUT = Duration.ofMinutes(5);
    private static final Duration MIN_RETRY_DELAY = Duration.ofMillis(1);
    private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(1);
    private static final Duration MIN_RATE_WINDOW = Duration.ofMillis(10);
    private static final Duration MAX_RATE_WINDOW = Duration.ofMinutes(1);
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9][a-z0-9._:-]{0,127}");

    private final Map<String, CapabilityResiliencePolicy> policies;
    private final Map<String, Set<AgentRuntimeDecisionType>> typedCapabilityBindings;

    CapabilityResiliencePolicyRegistry(
            CapabilityResilienceProperties properties,
            AgentRuntimeCapabilityRegistry capabilityRegistry
    ) {
        Objects.requireNonNull(properties, "properties");
        Objects.requireNonNull(capabilityRegistry, "capabilityRegistry");
        this.typedCapabilityBindings = typedCapabilityBindings(capabilityRegistry.extensionDefinitions());
        this.policies = validateAndFreeze(properties.getBindings(), typedCapabilityBindings.keySet());
    }

    CapabilityResiliencePolicy require(AgentRuntimeDecision decision) {
        if (decision == null || decision.type() == null) {
            throw new IllegalStateException("A runtime decision is required for resilience policy resolution");
        }
        String target = normalize(decision.target());
        Set<AgentRuntimeDecisionType> acceptedTypes = typedCapabilityBindings.get(target);
        String policyId = acceptedTypes != null && acceptedTypes.contains(decision.type())
                ? target
                : coreId(decision.type());
        CapabilityResiliencePolicy policy = policies.get(policyId);
        if (policy == null) {
            throw new IllegalStateException("Missing resilience policy binding: " + policyId);
        }
        return policy;
    }

    List<String> policyIds() {
        return policies.keySet().stream().sorted().toList();
    }

    private static Map<String, CapabilityResiliencePolicy> validateAndFreeze(
            Map<String, CapabilityResilienceProperties.Policy> configured,
            Set<String> typedIds
    ) {
        Map<String, CapabilityResilienceProperties.Policy> source = configured == null ? Map.of() : configured;
        if (source.size() > MAX_BINDINGS) {
            throw new IllegalStateException("Capability resilience bindings exceed the safe maximum of " + MAX_BINDINGS);
        }

        Set<String> coreIds = new LinkedHashSet<>();
        for (AgentRuntimeDecisionType type : AgentRuntimeDecisionType.values()) {
            coreIds.add(coreId(type));
        }
        Set<String> allowed = new LinkedHashSet<>(coreIds);
        for (String typedId : typedIds) {
            if (!allowed.add(typedId)) {
                throw new IllegalStateException("Typed capability resilience id conflicts with a core capability: " + typedId);
            }
        }

        Map<String, CapabilityResilienceProperties.Policy> normalized = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        for (Map.Entry<String, CapabilityResilienceProperties.Policy> entry : source.entrySet()) {
            String id = normalize(entry.getKey());
            if (!SAFE_ID.matcher(id).matches()) {
                throw new IllegalStateException("Unsafe capability resilience binding id: " + entry.getKey());
            }
            if (!allowed.contains(id)) {
                unknown.add(id);
            }
            if (normalized.putIfAbsent(id, entry.getValue()) != null) {
                throw new IllegalStateException("Duplicate capability resilience binding after normalization: " + id);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Unknown capability resilience bindings: " + unknown.stream().sorted().toList());
        }

        Set<String> missing = new LinkedHashSet<>(allowed);
        missing.removeAll(normalized.keySet());
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing capability resilience bindings: " + missing.stream().sorted().toList());
        }

        Map<String, CapabilityResiliencePolicy> validated = new LinkedHashMap<>();
        normalized.forEach((id, raw) -> validated.put(id, validate(id, raw)));
        return Map.copyOf(validated);
    }

    private static CapabilityResiliencePolicy validate(
            String id,
            CapabilityResilienceProperties.Policy raw
    ) {
        if (raw == null) {
            throw new IllegalStateException("Capability resilience policy is required: " + id);
        }
        CapabilityResilienceProperties.Operation operation = require(raw.getOperation(), id, "operation");
        Duration timeout = bounded(raw.getTimeout(), MIN_TIMEOUT, MAX_TIMEOUT, id, "timeout");
        int attempts = bounded(raw.getMaxAttempts(), 1, 5, id, "maxAttempts");
        Duration retryDelay = bounded(raw.getRetryDelay(), MIN_RETRY_DELAY, MAX_RETRY_DELAY, id, "retryDelay");
        Duration maxRetryDelay = bounded(raw.getMaxRetryDelay(), retryDelay, MAX_RETRY_DELAY, id, "maxRetryDelay");
        CapabilityResilienceProperties.IdempotencyRequirement idempotency = require(
                raw.getIdempotencyRequirement(), id, "idempotencyRequirement");
        int maxConcurrent = bounded(raw.getMaxConcurrentCalls(), 1, 1_000, id, "maxConcurrentCalls");
        int rateLimit = bounded(raw.getRateLimit(), 1, 10_000, id, "rateLimit");
        Duration rateWindow = bounded(raw.getRateWindow(), MIN_RATE_WINDOW, MAX_RATE_WINDOW, id, "rateWindow");

        if (operation == CapabilityResilienceProperties.Operation.LOCAL && attempts != 1) {
            throw new IllegalStateException("Local capability must not retry: " + id);
        }
        if (operation == CapabilityResilienceProperties.Operation.WRITE
                && attempts > 1
                && idempotency != CapabilityResilienceProperties.IdempotencyRequirement.KEY_OR_RECEIPT) {
            throw new IllegalStateException("Write retries require an idempotency key or receipt policy: " + id);
        }
        if (retryDelay.compareTo(timeout) >= 0) {
            throw new IllegalStateException("retryDelay must be shorter than timeout for capability: " + id);
        }

        return new CapabilityResiliencePolicy(
                id,
                operation,
                timeout,
                attempts,
                retryDelay,
                maxRetryDelay,
                idempotency,
                maxConcurrent,
                rateLimit,
                rateWindow
        );
    }

    private static Map<String, Set<AgentRuntimeDecisionType>> typedCapabilityBindings(
            List<AgentRuntimeCapabilityDefinition> definitions
    ) {
        Map<String, Set<AgentRuntimeDecisionType>> result = new LinkedHashMap<>();
        for (AgentRuntimeCapabilityDefinition definition : definitions == null
                ? List.<AgentRuntimeCapabilityDefinition>of()
                : definitions) {
            String id = normalize(definition == null ? null : definition.name());
            if (!SAFE_ID.matcher(id).matches()) {
                throw new IllegalStateException("Typed capability has no safe resilience id: " + id);
            }
            Set<AgentRuntimeDecisionType> accepted = definition.acceptedDecisionTypes() == null
                    ? Set.of()
                    : Set.copyOf(definition.acceptedDecisionTypes());
            if (accepted.isEmpty()) {
                throw new IllegalStateException("Typed capability has no accepted decision types: " + id);
            }
            if (result.putIfAbsent(id, accepted) != null) {
                throw new IllegalStateException("Duplicate typed capability resilience id: " + id);
            }
        }
        return Map.copyOf(result);
    }

    static String coreId(AgentRuntimeDecisionType type) {
        return Objects.requireNonNull(type, "type")
                .name()
                .toLowerCase(Locale.ROOT)
                .replace('_', '-');
    }

    static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private static <T> T require(T value, String id, String field) {
        if (value == null) {
            throw new IllegalStateException(field + " is required for capability resilience policy: " + id);
        }
        return value;
    }

    private static int bounded(int value, int minimum, int maximum, String id, String field) {
        if (value < minimum || value > maximum) {
            throw new IllegalStateException(field + " must be between " + minimum + " and " + maximum
                    + " for capability: " + id);
        }
        return value;
    }

    private static Duration bounded(
            Duration value,
            Duration minimum,
            Duration maximum,
            String id,
            String field
    ) {
        if (value == null || value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0) {
            throw new IllegalStateException(field + " must be between " + minimum + " and " + maximum
                    + " for capability: " + id);
        }
        return value;
    }
}
