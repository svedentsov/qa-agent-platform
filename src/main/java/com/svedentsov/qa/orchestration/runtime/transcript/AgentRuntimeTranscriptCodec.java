package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Redacted, canonical and bounded JSON boundary for the durable native transcript.
 */
@Component
public class AgentRuntimeTranscriptCodec {

    static final int MAX_SEED_BYTES = 131_072;
    static final int MAX_EVENT_BYTES = 65_536;
    static final int MAX_PROVIDER_USAGE_BYTES = 8_192;
    private static final int MAX_FALLBACK_TEXT_CHARS = 512;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final Set<String> FORBIDDEN_PERSISTED_KEYS = Set.of(
        "secret", "password", "token", "accesstoken", "refreshtoken",
        "authorization", "apikey", "storageuri", "storagepath", "storagekey",
        "filepath", "owner", "ownerid", "internalacl", "internalaccess",
        "internalpermission", "internalpermissions"
    );

    private final ObjectMapper mapper;

    public AgentRuntimeTranscriptCodec(ObjectMapper objectMapper) {
        this.mapper = (objectMapper == null ? new ObjectMapper() : objectMapper).copy()
            .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    public String encodeSeed(AgentRuntimeState state) {
        AgentRuntimeState value = Objects.requireNonNull(state, "state");
        AgentRuntimeCorrelationIds correlation = AgentRuntimeCorrelationIds.from(value.context());
        if (correlation == null) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED,
                "Native transcript requires authoritative runtime correlation."
            );
        }
        Map<String, Object> seed = new LinkedHashMap<>();
        seed.put("request", requestMap(value.request()));
        seed.put("traceId", value.context() == null ? "" : safe(value.context().traceId()));
        seed.put("contextScalars", contextScalars(value.context()));
        Object budget = value.context() == null
            ? null
            : value.context().payload().get(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY);
        if (budget instanceof AgentRuntimeBudget runtimeBudget) {
            seed.put("runtimeBudget", mapper.convertValue(runtimeBudget, MAP_TYPE));
        }
        seed.put("correlation", correlation.withoutToolCallId().toTraceMap());
        seed.put("capabilityProfile", value.catalog() == null ? "AGENT" : value.catalog().profile().name());
        seed.put("toolsetFingerprint", value.catalog() == null ? "" : value.catalog().toolsetFingerprint());
        String encoded = canonicalRedacted(seed);
        return requireBounded(encoded, MAX_SEED_BYTES, "seed");
    }

    String attachRecoveryPacket(
        String packetFreeSeedJson,
        AgentDurableContextPacketSnapshot snapshot
    ) {
        Map<String, Object> seed = mapper.convertValue(parse(packetFreeSeedJson), MAP_TYPE);
        if (seed.containsKey(AgentDurableContextPacketSnapshot.METADATA_KEY)) {
            throw invalid("Transcript seed already contains a recovery ContextPacket.");
        }
        seed.put(AgentDurableContextPacketSnapshot.METADATA_KEY,
            recoveryPacketMap(Objects.requireNonNull(snapshot, "snapshot")));
        try {
            return requireBounded(mapper.writeValueAsString(seed), MAX_SEED_BYTES, "seed");
        } catch (JsonProcessingException error) {
            throw invalid("Recovery ContextPacket cannot be attached to transcript seed.", error);
        }
    }

    String recoverySeedDigest(String seedJson) {
        Map<String, Object> seed = mapper.convertValue(parse(seedJson), MAP_TYPE);
        seed.remove(AgentDurableContextPacketSnapshot.METADATA_KEY);
        try {
            return sha256(mapper.writeValueAsString(seed));
        } catch (JsonProcessingException error) {
            throw invalid("Transcript seed cannot be fingerprinted without its recovery packet.", error);
        }
    }

    AgentDurableContextPacketSnapshot recoveryPacket(String seedJson) {
        JsonNode raw = parse(seedJson).path(AgentDurableContextPacketSnapshot.METADATA_KEY);
        if (!raw.isObject()) {
            return null;
        }
        return AgentDurableContextPacketSnapshot.from(mapper.convertValue(raw, MAP_TYPE));
    }

    private static Map<String, Object> recoveryPacketMap(AgentDurableContextPacketSnapshot snapshot) {
        return Map.of(
            "canonicalJson", snapshot.canonicalJson(),
            "digest", snapshot.digest(),
            "keyId", snapshot.keyId(),
            "schemaVersion", snapshot.schemaVersion(),
            "expiresAt", snapshot.expiresAt().toString()
        );
    }

    public String encodeDecision(AgentRuntimeDecision decision, int iteration) {
        AgentRuntimeDecision value = Objects.requireNonNull(decision, "decision");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iteration", Math.max(0, iteration));
        payload.put("decision", decisionMap(value));
        return requireBounded(canonicalRedacted(payload), MAX_EVENT_BYTES, "decision");
    }

    public String encodeObservation(AgentRuntimeObservation observation, int iteration) {
        AgentRuntimeObservation value = Objects.requireNonNull(observation, "observation");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("iteration", Math.max(0, iteration));
        payload.put("observation", observationMap(value));
        return boundedEvent(payload, "observation");
    }

    public String encodeTerminal(String answer, String status, String failureCode) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("status", safe(status));
        payload.put("answer", safe(answer));
        if (failureCode != null && !failureCode.isBlank()) {
            payload.put("failureCode", failureCode.trim());
        }
        return boundedEvent(payload, "terminal");
    }

    public String encodeProviderUsage(AgentRuntimeProviderUsage usage) {
        Map<String, Object> result = usage == null
            ? Map.of()
            : Map.of(
            "promptTokens", usage.promptTokens(),
            "completionTokens", usage.completionTokens(),
            "source", usage.source()
        );
        return requireBounded(canonicalRedacted(result), MAX_PROVIDER_USAGE_BYTES, "providerUsage");
    }

    /**
     * Stable semantic hash used to validate idempotent checkpoint replays.
     */
    public String payloadFingerprint(String json) {
        try {
            Object value = mapper.readValue(Objects.requireNonNull(json, "json"), Object.class);
            return sha256(mapper.writeValueAsString(value));
        } catch (JsonProcessingException error) {
            throw invalid("Transcript JSON cannot be canonicalized.", error);
        }
    }

    public String idempotencyKey(
        AgentRuntimeCorrelationIds correlation,
        AgentRuntimeDecision decision,
        int iteration
    ) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        if (ids.toolCallId() == null) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.CORRELATION_REQUIRED,
                "A pending tool decision requires toolCallId."
            );
        }
        return sha256(ids.runId() + "|" + ids.toolCallId() + "|" + iteration + "|" + encodeDecision(decision, iteration));
    }

    public UniversalRequest decodeRequest(String seedJson) {
        JsonNode request = parse(seedJson).path("request");
        if (!request.isObject()) {
            throw invalid("Durable transcript seed has no request object.");
        }
        try {
            return mapper.treeToValue(request, UniversalRequest.class);
        } catch (JsonProcessingException error) {
            throw invalid("Durable transcript request cannot be reconstructed.", error);
        }
    }

    public AgentRuntimeBudget decodeBudget(String seedJson) {
        JsonNode budget = parse(seedJson).path("runtimeBudget");
        if (!budget.isObject()) {
            return null;
        }
        try {
            return mapper.treeToValue(budget, AgentRuntimeBudget.class);
        } catch (JsonProcessingException error) {
            throw invalid("Durable transcript budget cannot be reconstructed.", error);
        }
    }

    public AgentContext reconstructContext(
        AgentRuntimeNativeRunRecord run,
        UniversalRequest request
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(
            request == null ? Map.of() : request.toAgentContext().payload()
        );
        JsonNode scalars = parse(run.seedPayloadJson()).path("contextScalars");
        if (scalars.isObject()) {
            payload.putAll(mapper.convertValue(scalars, MAP_TYPE));
        }
        AgentRuntimeBudget budget = decodeBudget(run.seedPayloadJson());
        if (budget != null) {
            payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, budget);
        }
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, run.correlation());
        String traceId = parse(run.seedPayloadJson()).path("traceId").asText("");
        return new AgentContext(run.sessionId(), traceId, payload);
    }

    public List<AgentRuntimeObservation> decodeObservations(List<AgentRuntimeNativeEventRecord> events) {
        List<AgentRuntimeObservation> observations = new ArrayList<>();
        for (AgentRuntimeNativeEventRecord event : events == null ? List.<AgentRuntimeNativeEventRecord>of() : events) {
            if (event.eventType() != AgentRuntimeNativeEventType.OBSERVATION_COMMITTED
                && event.eventType() != AgentRuntimeNativeEventType.PLANNER_REPAIR_COMMITTED
                && event.eventType() != AgentRuntimeNativeEventType.PROVIDER_FAILURE_COMMITTED) {
                continue;
            }
            JsonNode node = parse(event.payloadJson()).path("observation");
            if (node.isObject()) {
                observations.add(observation(node));
            }
        }
        return List.copyOf(observations);
    }

    public AgentRuntimeDecision decodeDecision(AgentRuntimeNativeEventRecord event) {
        if (event == null || event.eventType() != AgentRuntimeNativeEventType.DECISION_PENDING) {
            return null;
        }
        JsonNode node = parse(event.payloadJson()).path("decision");
        if (!node.isObject()) {
            throw invalid("Pending transcript event has no decision object.");
        }
        AgentRuntimeDecisionType type;
        try {
            type = AgentRuntimeDecisionType.valueOf(node.path("type").asText());
        } catch (IllegalArgumentException error) {
            throw invalid("Pending transcript decision type is unsupported.", error);
        }
        Map<String, Object> arguments = node.path("arguments").isObject()
            ? mapper.convertValue(node.path("arguments"), MAP_TYPE)
            : Map.of();
        JsonNode usageNode = node.path("providerUsage");
        AgentRuntimeProviderUsage usage = usageNode.isObject()
            ? new AgentRuntimeProviderUsage(
            usageNode.path("promptTokens").asLong(0),
            usageNode.path("completionTokens").asLong(0),
            usageNode.path("source").asText("provider")
        )
            : null;
        return new AgentRuntimeDecision(
            type,
            textOrNull(node.path("target")),
            arguments,
            textOrNull(node.path("rationale")),
            usage
        );
    }

    public List<UUID> evidenceIds(AgentRuntimeObservation observation) {
        if (observation == null || observation.details() == null) {
            return List.of();
        }
        Object raw = observation.details().get("evidenceIds");
        if (!(raw instanceof Iterable<?> values)) {
            return List.of();
        }
        Set<UUID> result = new LinkedHashSet<>();
        for (Object value : values) {
            try {
                UUID id = value instanceof UUID uuid ? uuid : UUID.fromString(String.valueOf(value));
                if (!result.add(id)) {
                    throw invalid("Observation evidenceIds contains a duplicate.");
                }
                if (result.size() > 64) {
                    throw invalid("Observation evidenceIds exceeds the transcript bound.");
                }
            } catch (IllegalArgumentException error) {
                throw invalid("Observation evidenceIds contains an invalid UUID.", error);
            }
        }
        return List.copyOf(result);
    }

    public AgentRuntimeState reconstructState(
        AgentRuntimeNativeRunRecord run,
        AgentCapabilityCatalog catalog,
        List<AgentRuntimeNativeEventRecord> events
    ) {
        UniversalRequest request = decodeRequest(run.seedPayloadJson());
        return new AgentRuntimeState(
            request,
            reconstructContext(run, request),
            Objects.requireNonNull(catalog, "catalog"),
            decodeObservations(events),
            run.iteration()
        );
    }

    private Map<String, Object> requestMap(UniversalRequest request) {
        return request == null ? Map.of() : mapper.convertValue(request, MAP_TYPE);
    }

    private Map<String, Object> contextScalars(AgentContext context) {
        if (context == null || context.payload() == null) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        context.payload().forEach((key, value) -> {
            if (key == null
                || AgentRuntimeCorrelationIds.CONTEXT_KEY.equals(key)
                || AgentTurnContextBuilder.RUNTIME_BUDGET_KEY.equals(key)) {
                return;
            }
            if (value instanceof String || value instanceof Number || value instanceof Boolean || value instanceof UUID) {
                result.put(key, value);
            }
        });
        return result;
    }

    private Map<String, Object> decisionMap(AgentRuntimeDecision decision) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", decision.type().name());
        put(result, "target", decision.target());
        result.put("arguments", AgentRuntimeDecisionArgumentsSnapshot.from(decision).values());
        put(result, "rationale", decision.rationale());
        if (decision.providerUsage() != null) {
            result.put("providerUsage", Map.of(
                "promptTokens", decision.providerUsage().promptTokens(),
                "completionTokens", decision.providerUsage().completionTokens(),
                "source", decision.providerUsage().source()
            ));
        }
        return result;
    }

    private Map<String, Object> observationMap(AgentRuntimeObservation observation) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("capabilityName", observation.capabilityName());
        result.put("status", observation.status().name());
        result.put("summary", observation.summary());
        result.put("details", observation.details());
        result.put("messageRole", observation.messageRole());
        result.put("messageName", observation.messageName());
        result.put("messageContent", observation.messageContent());
        result.put("plannerMessageContent", observation.plannerMessageContent());
        return result;
    }

    private AgentRuntimeObservation observation(JsonNode node) {
        AgentRuntimeObservation.Status status;
        try {
            status = AgentRuntimeObservation.Status.valueOf(node.path("status").asText("FAILURE"));
        } catch (IllegalArgumentException error) {
            status = AgentRuntimeObservation.Status.FAILURE;
        }
        Map<String, Object> details = node.path("details").isObject()
            ? mapper.convertValue(node.path("details"), MAP_TYPE)
            : Map.of();
        return new AgentRuntimeObservation(
            node.path("capabilityName").asText("runtime"),
            status,
            node.path("summary").asText(""),
            details,
            node.path("messageRole").asText("tool"),
            node.path("messageName").asText("runtime"),
            node.path("messageContent").asText(""),
            node.path("plannerMessageContent").asText("")
        );
    }

    private String boundedEvent(Map<String, Object> payload, String kind) {
        String encoded = canonicalRedacted(payload);
        if (bytes(encoded) <= MAX_EVENT_BYTES) {
            return encoded;
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("payloadTruncated", true);
        fallback.put("payloadKind", kind);
        fallback.put("originalPayloadHash", sha256(encoded));
        Object iteration = payload.get("iteration");
        if (iteration != null) {
            fallback.put("iteration", iteration);
        }
        if (payload.get("observation") instanceof Map<?, ?> observation) {
            Map<String, Object> boundedDetails = new LinkedHashMap<>();
            boundedDetails.put("payloadTruncated", true);
            if (observation.get("details") instanceof Map<?, ?> details) {
                if (details.get("evidenceIds") != null) {
                    boundedDetails.put("evidenceIds", details.get("evidenceIds"));
                }
                copyUuid(details, boundedDetails, AgentRuntimeContextKeys.PARENT_EXECUTION_ID);
                copyUuid(details, boundedDetails, AgentRuntimeContextKeys.CHILD_EXECUTION_ID);
            }
            fallback.put("observation", Map.of(
                "capabilityName", boundedSafeText(mapValue(observation, "capabilityName", "runtime")),
                "status", boundedSafeText(mapValue(observation, "status", "FAILURE")),
                "summary", "Large tool output was truncated at the durable transcript boundary.",
                "details", java.util.Collections.unmodifiableMap(boundedDetails),
                "messageRole", "tool",
                "messageName", boundedSafeText(mapValue(observation, "messageName", "runtime")),
                "messageContent", "Large tool output is stored outside the native transcript.",
                "plannerMessageContent", "Large tool output was truncated at the durable transcript boundary."
            ));
        } else if (payload.get("decision") instanceof Map<?, ?> decision) {
            fallback.put("decision", Map.of(
                "type", boundedSafeText(decision.get("type")),
                "arguments", Map.of("payloadTruncated", true)
            ));
        }
        return requireBounded(canonicalRedacted(fallback), MAX_EVENT_BYTES, kind);
    }

    private static void copyUuid(Map<?, ?> source, Map<String, Object> target, String key) {
        Object raw = source.get(key);
        if (raw == null) {
            return;
        }
        try {
            target.put(key, UUID.fromString(raw.toString()).toString());
        } catch (IllegalArgumentException ignored) {
            // Truncation fallback preserves only typed correlation UUIDs, never arbitrary text.
        }
    }

    private static Object mapValue(Map<?, ?> map, Object key, Object fallback) {
        Object value = map.get(key);
        return value == null ? fallback : value;
    }

    private String canonicalRedacted(Map<String, ?> payload) {
        try {
            return mapper.writeValueAsString(withoutForbiddenKeys(AgentRuntimeRedactor.redactMap(payload)));
        } catch (JsonProcessingException error) {
            throw invalid("Transcript payload is not JSON serializable.", error);
        }
    }

    private static Object withoutForbiddenKeys(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            map.forEach((rawKey, nested) -> {
                if (rawKey == null) {
                    return;
                }
                String key = String.valueOf(rawKey);
                String normalized = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (!FORBIDDEN_PERSISTED_KEYS.contains(normalized)) {
                    result.put(key, withoutForbiddenKeys(nested));
                }
            });
            return java.util.Collections.unmodifiableMap(result);
        }
        if (value instanceof Iterable<?> iterable) {
            List<Object> result = new ArrayList<>();
            iterable.forEach(item -> result.add(withoutForbiddenKeys(item)));
            return java.util.Collections.unmodifiableList(result);
        }
        return value;
    }

    private JsonNode parse(String json) {
        try {
            return mapper.readTree(Objects.requireNonNull(json, "json"));
        } catch (JsonProcessingException error) {
            throw invalid("Durable transcript JSON is invalid.", error);
        }
    }

    private static String requireBounded(String value, int maximum, String kind) {
        if (bytes(value) > maximum) {
            throw new AgentRuntimeTranscriptException(
                AgentRuntimeTranscriptFailureCode.PAYLOAD_TOO_LARGE,
                "The " + kind + " transcript payload exceeds its safe bound."
            );
        }
        return value;
    }

    private static int bytes(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8))
            );
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        }
    }

    private static void put(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : AgentRuntimeRedactor.redactText(value);
    }

    private static String boundedSafeText(Object value) {
        String text = safe(value == null ? "" : String.valueOf(value));
        return text.length() <= MAX_FALLBACK_TEXT_CHARS
            ? text
            : text.substring(0, MAX_FALLBACK_TEXT_CHARS);
    }

    private static String textOrNull(JsonNode node) {
        return node == null || node.isNull() || node.asText().isBlank() ? null : node.asText();
    }

    private static AgentRuntimeTranscriptException invalid(String message) {
        return invalid(message, null);
    }

    private static AgentRuntimeTranscriptException invalid(String message, Throwable cause) {
        return new AgentRuntimeTranscriptException(
            AgentRuntimeTranscriptFailureCode.INVALID_TRANSCRIPT,
            message,
            cause
        );
    }
}
