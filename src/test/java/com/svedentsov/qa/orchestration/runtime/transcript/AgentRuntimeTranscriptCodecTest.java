package com.svedentsov.qa.orchestration.runtime.transcript;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeBudget;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeProviderUsage;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentDurableContextPacketSnapshot;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeTranscriptCodecTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentRuntimeTranscriptCodec codec = new AgentRuntimeTranscriptCodec(mapper);

    @Test
    void decisionPayloadIsCanonicalBoundedAndDropsForbiddenKeysRecursively() throws Exception {
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_READ,
                "SOURCE_READ",
                Map.of(
                        "sourceId", UUID.randomUUID().toString(),
                        "maxTokens", 100,
                        "nested", List.of(Map.of(
                                "ownerId", "internal-owner",
                                "storageUri", "file:///private/path",
                                "safe", "visible"
                        ))
                ),
                "read exact source"
        );

        String encoded = codec.encodeDecision(decision, 2);
        JsonNode root = mapper.readTree(encoded);

        assertThat(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isLessThanOrEqualTo(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES);
        assertThat(encoded).doesNotContain("ownerId", "internal-owner", "storageUri", "private/path");
        assertThat(root.path("decision").path("arguments").path("maxTokens").asInt()).isEqualTo(100);
        assertThat(root.path("decision").path("arguments").path("nested").get(0).path("safe").asText())
                .isEqualTo("visible");
        assertThat(codec.payloadFingerprint(encoded)).isEqualTo(codec.payloadFingerprint(
                "{\"decision\":" + root.path("decision") + ",\"iteration\":2}"
        ));
    }

    @Test
    void idempotencyKeyBindsExactRunToolIterationAndDecision() {
        AgentRuntimeCorrelationIds correlation = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                "SOURCE_SEARCH",
                Map.of("query", "threshold", "limit", 3, "maxBytes", 1000, "maxTokens", 200),
                "search"
        );

        String first = codec.idempotencyKey(correlation, decision, 0);
        String replay = codec.idempotencyKey(correlation, decision, 0);
        String nextIteration = codec.idempotencyKey(correlation, decision, 1);

        assertThat(first).matches("^[0-9a-f]{64}$").isEqualTo(replay).isNotEqualTo(nextIteration);
        assertThat(AgentRuntimeActionSafety.classify(decision)).isEqualTo(AgentRuntimeActionSafety.PURE_READ);
        assertThat(AgentRuntimeActionSafety.classify(new AgentRuntimeDecision(
                AgentRuntimeDecisionType.CALL_AGENT, "agent", Map.of(), "side effect"
        )).automaticallyResumable()).isFalse();
    }

    @Test
    void seedPersistsAbsoluteDeadlineAsRecoveryScalar() throws Exception {
        AgentRuntimeCorrelationIds correlation = correlation();
        Instant deadline = Instant.parse("2026-07-10T10:00:30Z");
        UniversalRequest request = new UniversalRequest(
                "deadline recovery",
                correlation.sessionId(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        AgentContext context = new AgentRuntimeDeadline(deadline).attach(new AgentContext(
                correlation.sessionId(),
                "trace",
                Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation)
        ));
        AgentRuntimeState state = new AgentRuntimeState(
                request,
                context,
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        JsonNode seed = mapper.readTree(codec.encodeSeed(state));

        assertThat(seed.path("contextScalars").path(AgentRuntimeDeadline.CONTEXT_KEY).asText())
                .isEqualTo(deadline.toString());
    }

    @Test
    void recoveryPacketDoesNotChangeTheSeedIdentityAndCannotBeAttachedTwice() {
        AgentRuntimeCorrelationIds correlation = correlation();
        String seed = codec.encodeSeed(state(correlation, catalog()));
        AgentDurableContextPacketSnapshot snapshot = new AgentDurableContextPacketSnapshot(
                "{\"subject\":\"tester\"}",
                "a".repeat(64),
                "key-2026-07",
                "v1",
                Instant.parse("2026-07-13T10:00:00Z")
        );

        String attached = codec.attachRecoveryPacket(seed, snapshot);

        assertThat(codec.recoveryPacket(attached)).isEqualTo(snapshot);
        assertThat(codec.recoverySeedDigest(attached)).isEqualTo(codec.recoverySeedDigest(seed));
        assertThatThrownBy(() -> codec.attachRecoveryPacket(attached, snapshot))
                .isInstanceOf(AgentRuntimeTranscriptException.class)
                .hasMessageContaining("already contains");
        assertThat(codec.recoveryPacket(seed)).isNull();
    }

    @Test
    void boundsLargeObservationsAndPersistsOnlySafeTerminalAndUsageData() throws Exception {
        UUID evidenceId = UUID.randomUUID();
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();
        AgentRuntimeObservation largeObservation = new AgentRuntimeObservation(
                "artifact-reader",
                AgentRuntimeObservation.Status.SUCCESS,
                "x".repeat(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES + 1_024),
                Map.of(
                        "evidenceIds", List.of(evidenceId),
                        "parentExecutionId", parentExecutionId.toString(),
                        "childExecutionId", childExecutionId.toString(),
                        "secret", "super-secret"
                )
        );

        String encodedObservation = codec.encodeObservation(largeObservation, 5);
        JsonNode observation = mapper.readTree(encodedObservation);
        String terminal = codec.encodeTerminal("credential=super-secret", "FAILED", "CAPABILITY_FAILURE");
        JsonNode usage = mapper.readTree(codec.encodeProviderUsage(
                new AgentRuntimeProviderUsage(-3, 12, " local-provider ")));

        assertThat(encodedObservation.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isLessThanOrEqualTo(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES);
        assertThat(observation.path("payloadTruncated").asBoolean()).isTrue();
        assertThat(observation.path("observation").path("details").path("evidenceIds").get(0).asText())
                .isEqualTo(evidenceId.toString());
        assertThat(observation.path("observation").path("details").path("parentExecutionId").asText())
                .isEqualTo(parentExecutionId.toString());
        assertThat(observation.path("observation").path("details").path("childExecutionId").asText())
                .isEqualTo(childExecutionId.toString());
        assertThat(encodedObservation).doesNotContain("super-secret");
        assertThat(terminal).doesNotContain("super-secret");
        assertThat(usage.path("promptTokens").asLong()).isZero();
        assertThat(usage.path("completionTokens").asLong()).isEqualTo(12L);
        assertThat(usage.path("source").asText()).isEqualTo("local-provider");
        assertThat(codec.encodeProviderUsage(null)).isEqualTo("{}");
    }

    @Test
    void decodesDurableDecisionAndObservationFormsAndRejectsInvalidEvidence() {
        AgentRuntimeCorrelationIds correlation = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                "source-index",
                Map.of("query", "release readiness", "limit", 2),
                "find relevant evidence",
                new AgentRuntimeProviderUsage(10, 4, "planner")
        );
        AgentRuntimeNativeEventRecord decisionEvent = event(
                correlation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                correlation.toolCallId(),
                codec.encodeDecision(decision, 3)
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "source-index",
                AgentRuntimeObservation.Status.SUCCESS,
                "one source found",
                Map.of("evidenceIds", List.of(UUID.randomUUID()))
        );
        String observationPayload = codec.encodeObservation(observation, 3);

        AgentRuntimeDecision decoded = codec.decodeDecision(decisionEvent);
        List<AgentRuntimeObservation> decodedObservations = codec.decodeObservations(List.of(
                event(correlation, AgentRuntimeNativeEventType.RUN_STARTED, null, "{}"),
                event(correlation, AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                        correlation.toolCallId(), observationPayload),
                event(correlation, AgentRuntimeNativeEventType.PLANNER_REPAIR_COMMITTED,
                        correlation.toolCallId(), observationPayload),
                event(correlation, AgentRuntimeNativeEventType.PROVIDER_FAILURE_COMMITTED,
                        correlation.toolCallId(), observationPayload)
        ));

        assertThat(decoded.type()).isEqualTo(AgentRuntimeDecisionType.SOURCE_SEARCH);
        assertThat(decoded.target()).isEqualTo("source-index");
        assertThat(decoded.arguments()).containsEntry("query", "release readiness");
        assertThat(decoded.providerUsage()).isEqualTo(new AgentRuntimeProviderUsage(10, 4, "planner"));
        assertThat(decodedObservations).hasSize(3).allSatisfy(value -> {
            assertThat(value.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
            assertThat(value.summary()).isEqualTo("one source found");
        });
        assertThat(codec.decodeDecision(null)).isNull();

        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        assertThat(codec.evidenceIds(new AgentRuntimeObservation(
                "evidence", AgentRuntimeObservation.Status.SUCCESS, "ok",
                Map.of("evidenceIds", List.of(first.toString(), second)))))
                .containsExactly(first, second);
        assertThatThrownBy(() -> codec.evidenceIds(new AgentRuntimeObservation(
                "evidence", AgentRuntimeObservation.Status.SUCCESS, "duplicate",
                Map.of("evidenceIds", List.of(first, first)))))
                .isInstanceOf(AgentRuntimeTranscriptException.class)
                .hasMessageContaining("duplicate");
        assertThatThrownBy(() -> codec.decodeDecision(event(
                correlation,
                AgentRuntimeNativeEventType.DECISION_PENDING,
                correlation.toolCallId(),
                "{\"decision\":{\"type\":\"NOT_A_DECISION\"}}")))
                .isInstanceOf(AgentRuntimeTranscriptException.class)
                .hasMessageContaining("unsupported");
    }

    @Test
    void reconstructsRequestContextBudgetAndObservationHistoryFromTheDurableTranscript() {
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentCapabilityCatalog catalog = catalog();
        AgentRuntimeState original = state(correlation, catalog);
        String seed = codec.encodeSeed(original);
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "verification",
                AgentRuntimeObservation.Status.SUCCESS,
                "requirements verified",
                Map.of("evidenceIds", List.of(UUID.randomUUID()))
        );
        AgentRuntimeNativeRunRecord run = new AgentRuntimeNativeRunRecord(
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                AgentRuntimeNativeRunStatus.RUNNING,
                catalog.profile().name(),
                catalog.toolsetFingerprint(),
                seed,
                codec.payloadFingerprint(seed),
                1,
                4,
                2,
                null,
                null,
                null,
                null,
                null,
                Instant.parse("2026-07-12T10:00:00Z"),
                Instant.parse("2026-07-12T10:00:00Z"),
                null,
                1
        );

        AgentRuntimeState reconstructed = codec.reconstructState(run, catalog, List.of(event(
                correlation,
                AgentRuntimeNativeEventType.OBSERVATION_COMMITTED,
                UUID.randomUUID(),
                codec.encodeObservation(observation, 4)
        )));

        assertThat(codec.decodeRequest(seed).query()).isEqualTo("reconstruct transcript");
        assertThat(codec.decodeBudget(seed)).isEqualTo(new AgentRuntimeBudget(3, 5, 60, 1_000, 100));
        assertThat(reconstructed.request().query()).isEqualTo("reconstruct transcript");
        assertThat(reconstructed.context().traceId()).isEqualTo("trace-77");
        assertThat(reconstructed.context().payload()).containsEntry("locale", "ru");
        assertThat(AgentRuntimeCorrelationIds.from(reconstructed.context())).isEqualTo(correlation);
        assertThat(reconstructed.observations()).singleElement().satisfies(restored -> {
            assertThat(restored.capabilityName()).isEqualTo("verification");
            assertThat(restored.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
            assertThat(restored.summary()).isEqualTo("requirements verified");
            assertThat(restored.details().get("evidenceIds").toString())
                    .contains(observation.details().get("evidenceIds").toString());
        });
        assertThat(reconstructed.iteration()).isEqualTo(4);
    }

    @Test
    void coversMissingMalformedAndOptionalDurableDecisionObservationForms() {
        AgentRuntimeCorrelationIds correlation = correlation();
        assertThat(codec.decodeDecision(event(correlation,
            AgentRuntimeNativeEventType.RUN_STARTED, null, "{}"))).isNull();
        assertThatThrownBy(() -> codec.decodeDecision(event(correlation,
            AgentRuntimeNativeEventType.DECISION_PENDING, UUID.randomUUID(),
            "{\"decision\":[]}")))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("no decision object");

        AgentRuntimeDecision minimal = codec.decodeDecision(event(correlation,
            AgentRuntimeNativeEventType.DECISION_PENDING, UUID.randomUUID(), """
                {"decision":{"type":"FINAL_ANSWER","target":null,"rationale":" ","arguments":[]}}
                """));
        assertThat(minimal.type()).isEqualTo(AgentRuntimeDecisionType.FINAL_ANSWER);
        assertThat(minimal.target()).isNull();
        assertThat(minimal.rationale()).isNull();
        assertThat(minimal.arguments()).isEmpty();
        assertThat(minimal.providerUsage()).isNull();

        AgentRuntimeNativeEventRecord missingObservation = event(correlation,
            AgentRuntimeNativeEventType.OBSERVATION_COMMITTED, UUID.randomUUID(), "{}");
        AgentRuntimeNativeEventRecord malformedFields = event(correlation,
            AgentRuntimeNativeEventType.PLANNER_REPAIR_COMMITTED, UUID.randomUUID(), """
                {"observation":{"status":"UNKNOWN","details":[],"summary":"fallback"}}
                """);
        assertThat(codec.decodeObservations(null)).isEmpty();
        assertThat(codec.decodeObservations(List.of(missingObservation, malformedFields)))
            .singleElement()
            .satisfies(value -> {
                assertThat(value.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                assertThat(value.details()).isEmpty();
                assertThat(value.capabilityName()).isEqualTo("runtime");
            });
        assertThatThrownBy(() -> codec.decodeRequest("{}"))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("no request object");
        assertThat(codec.decodeBudget("{}"))
            .isNull();
        assertThatThrownBy(() -> codec.payloadFingerprint("{"))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("canonicalized");
    }

    @Test
    void coversContextScalarFilteringAndEveryOversizeFallbackShape() throws Exception {
        assertThat((Map<?, ?>) invoke("contextScalars", (Object) null)).isEqualTo(Map.of());
        AgentRuntimeCorrelationIds correlation = correlation();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY,
            new AgentRuntimeBudget(1, 1, 1, 1, 1));
        payload.put("string", "value");
        payload.put("number", 7);
        payload.put("boolean", true);
        payload.put("uuid", UUID.randomUUID());
        payload.put("nested", List.of("not-scalar"));
        @SuppressWarnings("unchecked")
        Map<String, Object> scalars = (Map<String, Object>) invoke("contextScalars",
            new AgentContext(correlation.sessionId(), "trace", payload));
        assertThat(scalars).containsKeys("string", "number", "boolean", "uuid")
            .doesNotContainKeys(AgentRuntimeCorrelationIds.CONTEXT_KEY,
                AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, "nested");

        JsonNode terminal = mapper.readTree((String) invoke("boundedEvent", Map.of(
            "status", "FAILED",
            "padding", "x".repeat(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES + 1_000)), "terminal"));
        assertThat(terminal.path("payloadTruncated").asBoolean()).isTrue();
        assertThat(terminal.has("observation")).isFalse();
        assertThat(terminal.has("decision")).isFalse();

        Map<String, Object> largeDecision = new LinkedHashMap<>();
        largeDecision.put("decision", Map.of(
            "type", "x".repeat(600),
            "arguments", Map.of("query", "x".repeat(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES))));
        largeDecision.put("padding", "x".repeat(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES));
        String decisionFallback = invoke("boundedEvent", largeDecision, "decision");
        JsonNode decodedDecision = mapper.readTree(decisionFallback);
        assertThat(decodedDecision.path("decision").path("type").asText()).hasSize(512);

        Map<String, Object> largeObservation = new LinkedHashMap<>();
        largeObservation.put("iteration", 9);
        largeObservation.put("padding", "x".repeat(AgentRuntimeTranscriptCodec.MAX_EVENT_BYTES));
        Map<String, Object> observationFields = new LinkedHashMap<>();
        observationFields.put("capabilityName", "x".repeat(600));
        observationFields.put("status", "SUCCESS");
        observationFields.put("details", Map.of());
        observationFields.put("messageName", null);
        largeObservation.put("observation", observationFields);
        String observationFallback = invoke("boundedEvent", largeObservation, "observation");
        JsonNode decodedObservation = mapper.readTree(observationFallback);
        assertThat(decodedObservation.path("iteration").asInt()).isEqualTo(9);
        assertThat(decodedObservation.path("observation").path("capabilityName").asText()).hasSize(512);
        assertThat(decodedObservation.path("observation").path("messageName").asText())
            .isEqualTo("runtime");
    }

    @Test
    void rejectsEveryEvidenceAndLowLevelPayloadBound() {
        assertThat(codec.evidenceIds(null)).isEmpty();
        assertThat(codec.evidenceIds(new AgentRuntimeObservation(
            "tool", AgentRuntimeObservation.Status.SUCCESS, "ok",
            Map.of("evidenceIds", "not-a-list")))).isEmpty();
        assertThatThrownBy(() -> codec.evidenceIds(new AgentRuntimeObservation(
            "tool", AgentRuntimeObservation.Status.SUCCESS, "bad",
            Map.of("evidenceIds", List.of("not-a-uuid")))))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("invalid UUID");
        List<UUID> tooMany = java.util.stream.IntStream.range(0, 65)
            .mapToObj(ignored -> UUID.randomUUID())
            .toList();
        assertThatThrownBy(() -> codec.evidenceIds(new AgentRuntimeObservation(
            "tool", AgentRuntimeObservation.Status.SUCCESS, "many",
            Map.of("evidenceIds", tooMany))))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("exceeds");

        assertThat((int) invoke("bytes", (Object) null)).isZero();
        assertThat((String) invoke("safe", (Object) null)).isEmpty();
        assertThat((String) invoke("boundedSafeText", (Object) null)).isEmpty();
        assertThat((String) invoke("boundedSafeText", "short")).isEqualTo("short");
        assertThat((String) invoke("boundedSafeText", "x".repeat(600))).hasSize(512);
        assertThat((String) invoke("requireBounded", "ok", 2, "test")).isEqualTo("ok");
        assertThatThrownBy(() -> invoke("requireBounded", "too large", 2, "test"))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("safe bound");
    }

    @Test
    void coversRemainingNullAndOptionalSerializationHelpers() throws Exception {
        AgentRuntimeTranscriptCodec defaultMapperCodec = new AgentRuntimeTranscriptCodec(null);
        assertThat(defaultMapperCodec.encodeProviderUsage(null)).isEqualTo("{}");

        AgentRuntimeDecision decision = new AgentRuntimeDecision(
            AgentRuntimeDecisionType.SOURCE_SEARCH, "source", Map.of(), "search");
        assertThatThrownBy(() -> codec.idempotencyKey(correlation(), decision, 0))
            .isInstanceOf(AgentRuntimeTranscriptException.class)
            .hasMessageContaining("toolCallId");
        assertThat((Map<?, ?>) invoke("requestMap", (Object) null)).isEmpty();

        Map<String, Object> target = new LinkedHashMap<>();
        invoke("put", target, "missing", null);
        invoke("put", target, "present", "value");
        assertThat(target).containsOnly(Map.entry("present", "value"));

        Map<Object, Object> withNullKey = new LinkedHashMap<>();
        withNullKey.put(null, "ignored");
        withNullKey.put("safe", List.of(Map.of("value", 1)));
        @SuppressWarnings("unchecked")
        Map<Object, Object> filtered = (Map<Object, Object>) invoke(
            "withoutForbiddenKeys", withNullKey);
        assertThat(filtered).containsOnlyKeys("safe");

        JsonNode terminal = mapper.readTree(codec.encodeTerminal("answer", "FAILED", " "));
        assertThat(terminal.has("failureCode")).isFalse();
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(String method, Object... arguments) {
        return (T) ReflectionTestUtils.invokeMethod(codec, method, arguments);
    }

    private static AgentRuntimeState state(
            AgentRuntimeCorrelationIds correlation,
            AgentCapabilityCatalog catalog
    ) {
        UniversalRequest request = new UniversalRequest(
                "reconstruct transcript",
                correlation.sessionId(),
                null,
                "release-check",
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        payload.put(AgentTurnContextBuilder.RUNTIME_BUDGET_KEY, new AgentRuntimeBudget(3, 5, 60, 1_000, 100));
        payload.put("locale", "ru");
        payload.put("secret", "not-persisted");
        return new AgentRuntimeState(
                request,
                new AgentContext(correlation.sessionId(), "trace-77", payload),
                catalog,
                List.of(),
                4
        );
    }

    private static AgentCapabilityCatalog catalog() {
        return new AgentCapabilityCatalog(3, CapabilityProfile.AGENT,
                Instant.parse("2026-07-12T10:00:00Z"), List.of(), List.of());
    }

    private static AgentRuntimeNativeEventRecord event(
            AgentRuntimeCorrelationIds correlation,
            AgentRuntimeNativeEventType type,
            UUID toolCallId,
            String payload
    ) {
        return new AgentRuntimeNativeEventRecord(
                UUID.randomUUID(),
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                correlation.taskId(),
                1,
                type,
                toolCallId,
                null,
                null,
                null,
                null,
                null,
                payload,
                "payload-hash",
                "{}",
                List.of(),
                Instant.parse("2026-07-12T10:00:00Z")
        );
    }

    private static AgentRuntimeCorrelationIds correlation() {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }
}
