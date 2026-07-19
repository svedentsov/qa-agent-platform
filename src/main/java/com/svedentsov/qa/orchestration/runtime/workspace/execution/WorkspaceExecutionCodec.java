package com.svedentsov.qa.orchestration.runtime.workspace.execution;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;

/** Canonical bounded codec shared by the start command and verified worker receipt. */
final class WorkspaceExecutionCodec {

    static final int MAX_PLAN_BYTES = 1_048_576;
    static final int MAX_RECEIPT_BYTES = 262_144;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_WIDTH = 256;
    private static final int MAX_NODES = 8_192;
    private static final int MAX_STRING = 262_144;

    private final ObjectMapper mapper;

    WorkspaceExecutionCodec(ObjectMapper objectMapper) {
        ObjectMapper source = objectMapper == null
                ? new ObjectMapper().findAndRegisterModules()
                : objectMapper;
        this.mapper = source.copy()
                .findAndRegisterModules()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
        this.mapper.getFactory().setStreamReadConstraints(StreamReadConstraints.builder()
                .maxNestingDepth(MAX_DEPTH)
                .maxStringLength(MAX_STRING)
                .maxNumberLength(128)
                .build());
    }

    EncodedPayload encodePlan(WorkspaceExecutionContracts.RunPlan plan) {
        WorkspaceExecutionContracts.RunPlan value = Objects.requireNonNull(plan, "plan");
        List<Map<String, Object>> steps = value.steps().stream()
                .sorted(Comparator.comparing(WorkspaceExecutionContracts.StepPlan::stepKey))
                .map(this::stepMap)
                .toList();
        WorkspaceExecutionContracts.RouteBinding route = value.route();
        WorkspaceExecutionContracts.FrozenProfileBinding profile = value.profile();
        Map<String, Object> routeMap = Map.of(
                "routeId", route.routeId().toString(),
                "journey", route.journey().name(),
                "schemaVersion", route.schemaVersion(),
                "definitionId", route.definitionId(),
                "definitionVersion", route.definitionVersion(),
                "definitionHash", route.definitionHash(),
                "snapshotHash", route.snapshotHash());
        Map<String, Object> profileMap = Map.of(
                "runtimeModeId", profile.runtimeModeId(),
                "runtimeModeFingerprint", profile.runtimeModeFingerprint(),
                "profileHash", profile.profileHash());
        return encode(Map.of(
                        "schemaVersion", "1.0",
                        "route", routeMap,
                        "frozenProfile", profileMap,
                        "steps", steps),
                MAX_PLAN_BYTES,
                "workspace plan");
    }

    EncodedPayload encodeReceipt(WorkspaceExecutionContracts.VerifiedReceipt verified) {
        WorkspaceExecutionContracts.VerifiedReceipt value = Objects.requireNonNull(verified, "verified");
        WorkspaceExecutionContracts.WorkerReceipt receipt = value.receipt();
        List<Map<String, Object>> artifacts = value.artifacts().stream()
                .map(artifact -> Map.<String, Object>of(
                        "artifactId", artifact.artifactId().toString(),
                        "artifactType", artifact.artifactType(),
                        "contentHash", artifact.contentHash(),
                        "size", artifact.size(),
                        "verificationId", artifact.verificationId()
                ))
                .toList();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("schemaVersion", "1.0");
        payload.put("receiptId", receipt.receiptId().toString());
        payload.put("workspaceId", receipt.workspaceId().toString());
        payload.put("boardId", receipt.boardId().toString());
        payload.put("runId", receipt.runId().toString());
        payload.put("stepId", receipt.stepId().toString());
        payload.put("taskId", receipt.taskId().toString());
        payload.put("tenantId", value.scope().tenantId());
        payload.put("projectId", value.scope().projectId().toString());
        payload.put("sessionId", value.scope().sessionId().toString());
        payload.put("workerId", receipt.workerId());
        payload.put("fencingToken", receipt.fencingToken());
        payload.put("capabilityId", receipt.capabilityId());
        payload.put("capabilityVersion", receipt.capabilityVersion());
        payload.put("inputHash", receipt.inputHash());
        payload.put("outputHash", receipt.outputHash());
        payload.put("outcome", receipt.outcome().name());
        payload.put("exitCode", receipt.exitCode());
        payload.put("artifacts", artifacts);
        payload.put("verifierId", value.verifierId());
        payload.put("verificationEvidenceHash", value.verificationEvidenceHash());
        payload.put("verifiedAt", value.verifiedAt().toString());
        return encode(payload, MAX_RECEIPT_BYTES, "workspace receipt");
    }

    String inputJson(Map<String, Object> input) {
        return encode(input == null ? Map.of() : input, MAX_RECEIPT_BYTES, "workspace step input").json();
    }

    String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(Objects.requireNonNull(value, "value").getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    List<UUID> uuidList(Object raw) {
        if (raw == null) {
            return List.of();
        }
        try {
            JsonNode node = mapper.readTree(raw.toString());
            if (!node.isArray() || node.size() > MAX_WIDTH) {
                throw new IllegalArgumentException("UUID result is not a bounded JSON array");
            }
            List<UUID> result = new ArrayList<>();
            for (JsonNode item : node) {
                result.add(UUID.fromString(item.asText()));
            }
            return List.copyOf(result);
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalid("Database returned an invalid UUID list", error);
        }
    }

    private Map<String, Object> stepMap(WorkspaceExecutionContracts.StepPlan step) {
        String inputJson = inputJson(step.input());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("stepId", step.stepId().toString());
        result.put("stepKey", step.stepKey());
        result.put("queueTaskId", step.queueTaskId().toString());
        result.put("dependsOnStepIds", step.dependsOnStepIds().stream()
                .map(UUID::toString).sorted().toList());
        result.put("capabilityId", step.capabilityId());
        result.put("capabilityVersion", step.capabilityVersion());
        result.put("capabilityType", step.capabilityType().name());
        result.put("assignedAgent", step.assignedAgent());
        result.put("capabilityProfile", step.capabilityProfile());
        result.put("inputJson", inputJson);
        result.put("inputHash", sha256(inputJson));
        result.put("traceId", step.traceId());
        return Map.copyOf(result);
    }

    private EncodedPayload encode(Object value, int maxBytes, String description) {
        validateShape(value, 0, new ShapeBudget(), new IdentityHashMap<>());
        try {
            String json = mapper.writeValueAsString(canonicalize(value));
            int bytes = json.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > maxBytes) {
                throw new IllegalArgumentException(description + " exceeds " + maxBytes + " bytes");
            }
            return new EncodedPayload(json, sha256(json));
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalid(description + " cannot be encoded canonically", error);
        }
    }

    private Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream().map(this::canonicalize).toList();
        }
        if (value != null && value.getClass().isArray()) {
            List<Object> items = new ArrayList<>();
            for (int index = 0; index < Array.getLength(value); index++) {
                items.add(canonicalize(Array.get(value, index)));
            }
            return List.copyOf(items);
        }
        if (value instanceof UUID || value instanceof Instant || value instanceof Enum<?>) {
            return value.toString();
        }
        return value;
    }

    private void validateShape(
            Object value,
            int depth,
            ShapeBudget budget,
            IdentityHashMap<Object, Boolean> visiting
    ) {
        if (depth > MAX_DEPTH || ++budget.nodes > MAX_NODES) {
            throw new IllegalArgumentException("workspace payload exceeds structural limits");
        }
        if (value == null || value instanceof Number || value instanceof Boolean
                || value instanceof UUID || value instanceof Instant || value instanceof Enum<?>) {
            return;
        }
        if (value instanceof CharSequence text) {
            if (text.length() > MAX_STRING) {
                throw new IllegalArgumentException("workspace payload string exceeds its limit");
            }
            return;
        }
        if (visiting.put(value, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("workspace payload contains a cycle");
        }
        try {
            if (value instanceof Map<?, ?> map) {
                if (map.size() > MAX_WIDTH || map.keySet().stream().anyMatch(key -> !(key instanceof String))) {
                    throw new IllegalArgumentException("workspace payload map is too wide or has a non-text key");
                }
                map.forEach((key, item) -> {
                    validateShape(key, depth + 1, budget, visiting);
                    validateShape(item, depth + 1, budget, visiting);
                });
                return;
            }
            if (value instanceof Collection<?> collection) {
                if (collection.size() > MAX_WIDTH) {
                    throw new IllegalArgumentException("workspace payload collection is too wide");
                }
                collection.forEach(item -> validateShape(item, depth + 1, budget, visiting));
                return;
            }
            if (value.getClass().isArray()) {
                if (Array.getLength(value) > MAX_WIDTH) {
                    throw new IllegalArgumentException("workspace payload array is too wide");
                }
                for (int index = 0; index < Array.getLength(value); index++) {
                    validateShape(Array.get(value, index), depth + 1, budget, visiting);
                }
                return;
            }
            throw new IllegalArgumentException("workspace payload contains unsupported type "
                    + value.getClass().getName());
        } finally {
            visiting.remove(value);
        }
    }

    private WorkspaceExecutionException invalid(String message, Throwable cause) {
        return new WorkspaceExecutionException(WorkspaceExecutionFailureCode.INVALID_COMMAND, message, cause);
    }

    record EncodedPayload(String json, String digest) {
        EncodedPayload {
            Objects.requireNonNull(json, "json");
            Objects.requireNonNull(digest, "digest");
        }
    }

    private static final class ShapeBudget {
        private int nodes;
    }
}
