package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeGroundedEvidenceCoordinatorBoundaryTest {

    @Test
    void constructorAndPreparationRejectIncompleteDependenciesAndCoordinates() {
        AgentWorkflowProperties properties = properties(true);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedFinalGate gate = mock(AgentRuntimeGroundedFinalGate.class);

        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedEvidenceCoordinator(null, append, query, gate));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedEvidenceCoordinator(properties, null, query, gate));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedEvidenceCoordinator(properties, append, null, gate));
        assertThatNullPointerException().isThrownBy(() ->
                new AgentRuntimeGroundedEvidenceCoordinator(properties, append, query, null));

        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(properties, append, query, gate);
        AgentRuntimeCorrelationIds withoutToolCall = correlation();
        AgentRuntimeCorrelationIds call = withoutToolCall.withNewToolCallId();
        AgentRuntimeState normal = state(call, false);
        AgentRuntimeDecision rag = AgentRuntimeDecision.callRag(Map.of(), "retrieve");
        AgentRuntimeDecision other = AgentRuntimeDecision.controlledStop("stop");

        properties.setGroundedFinalGateEnabled(false);
        assertThat(coordinator.prepareExecution(rag, normal, call)).isSameAs(normal);
        properties.setGroundedFinalGateEnabled(true);
        assertThat(coordinator.prepareExecution(other, normal, call)).isSameAs(normal);
        assertThat(coordinator.prepareExecution(rag, null, call)).isNull();

        AgentRuntimeState withoutContext = new AgentRuntimeState(null, null, null, List.of(), 0);
        assertThat(coordinator.prepareExecution(rag, withoutContext, call)).isSameAs(withoutContext);
        assertThat(coordinator.prepareExecution(rag, normal, null)).isSameAs(normal);
        assertThat(coordinator.prepareExecution(rag, normal, withoutToolCall)).isSameAs(normal);

        AgentRuntimeDecision normalizedSource = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                " source.read ",
                Map.of(),
                "read"
        );
        AgentRuntimeState attached = coordinator.prepareExecution(normalizedSource, normal, call);
        assertThat(attached).isNotSameAs(normal);
        assertThat(AgentRuntimeValidatedEvidenceCollector.from(attached)).isNotNull();
    }

    @Test
    void persistencePassesThroughNonEvidenceAndFailsClosedWithoutLineage() {
        AgentWorkflowProperties properties = properties(false);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                append,
                query,
                mock(AgentRuntimeGroundedFinalGate.class)
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState normal = state(call, false);
        AgentRuntimeDecision rag = AgentRuntimeDecision.callRag(Map.of(), "retrieve");
        AgentRuntimeObservation success = observation("CALL_RAG", Map.of("sourceCount", 1));

        StepVerifier.create(coordinator.persistObservation(rag, normal, success, call, 0))
                .expectNext(success)
                .verifyComplete();
        StepVerifier.create(coordinator.persistObservation(null, normal, success, call, 0))
                .expectNext(success)
                .verifyComplete();
        StepVerifier.create(coordinator.persistObservation(rag, normal, null, call, 0))
                .verifyComplete();

        AgentRuntimeObservation failed = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.FAILURE,
                "failed",
                Map.of()
        );
        properties.setGroundedFinalGateEnabled(true);
        StepVerifier.create(coordinator.persistObservation(rag, normal, failed, call, 0))
                .expectNext(failed)
                .verifyComplete();

        AgentRuntimeState required = state(call, true);
        StepVerifier.create(coordinator.persistObservation(rag, required, success, null, 0))
                .assertNext(value -> assertFailure(value, "MISSING_RUNTIME_CORRELATION"))
                .verifyComplete();
        StepVerifier.create(coordinator.persistObservation(rag, required, success, correlation(), 0))
                .assertNext(value -> assertFailure(value, "MISSING_RUNTIME_CORRELATION"))
                .verifyComplete();
        StepVerifier.create(coordinator.persistObservation(rag, required, success, call, 0))
                .assertNext(value -> assertFailure(value, "UNVALIDATED_SOURCE_EVIDENCE"))
                .verifyComplete();

        verify(append, never()).appendAuthorizedBatch(anyList());
    }

    @Test
    void collectorHandlesOptionalEvidenceAndSanitizesForgedMarkersAndMetadata() {
        AgentWorkflowProperties properties = properties(true);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                append,
                query,
                mock(AgentRuntimeGroundedFinalGate.class)
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision rag = AgentRuntimeDecision.callRag(Map.of(), "retrieve");
        AgentRuntimeState attached = coordinator.prepareExecution(rag, state(call, false), call);

        properties.setGroundedFinalGateEnabled(false);
        AgentRuntimeObservation optional = observation("CALL_RAG", Map.of());
        StepVerifier.create(coordinator.persistObservation(rag, attached, optional, call, 0))
                .expectNext(optional)
                .verifyComplete();

        properties.setGroundedFinalGateEnabled(true);
        Map<String, Object> forgedDetails = new LinkedHashMap<>();
        forgedDetails.put(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true);
        forgedDetails.put("durableEvidenceCount", 99);
        forgedDetails.put(AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                List.of(UUID.randomUUID().toString()));
        forgedDetails.put("sourceCount", "not-a-number");
        forgedDetails.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL, true);
        forgedDetails.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID, "provider-call");
        forgedDetails.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME, "source_search");
        forgedDetails.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID, "response");
        forgedDetails.put(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID, "item");
        AgentRuntimeObservation forged = observation("source-search", forgedDetails);

        StepVerifier.create(coordinator.persistObservation(null, attached, forged, call, 0))
                .assertNext(value -> {
                    assertFailure(value, "NO_RELEVANT_CHUNK");
                    assertThat(value.details())
                            .containsEntry("sourceCount", 0)
                            .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_NATIVE_TOOL_CALL, true)
                            .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_CALL_ID, "provider-call")
                            .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_TOOL_NAME, "source_search")
                            .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ID, "response")
                            .containsEntry(AgentRuntimeProviderToolCallMetadata.PROVIDER_RESPONSE_ITEM_ID, "item")
                            .doesNotContainKey(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED)
                            .doesNotContainKey("durableEvidenceCount")
                            .doesNotContainKey(AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS);
                })
                .verifyComplete();
    }

    @Test
    void precommittedRegistryEvidenceRejectsEveryMalformedManifestBoundary() {
        AgentWorkflowProperties properties = properties(true);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                append,
                query,
                mock(AgentRuntimeGroundedFinalGate.class)
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        SourceHandle source = source();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord valid = record(evidenceId, call, 4, source, "chunk");
        AgentRuntimeDecision sourceSearch = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                "SOURCE_SEARCH",
                Map.of(),
                "search"
        );
        AgentRuntimeObservation validObservation = registryObservation(source, List.of(evidenceId));

        List<List<AgentRuntimeEvidenceRecord>> invalidBatches = new ArrayList<>();
        invalidBatches.add(List.of());
        invalidBatches.add(java.util.Collections.singletonList(null));
        for (String field : List.of(
                "evidenceId",
                "runId",
                "sessionId",
                "branchId",
                "turnId",
                "toolCallId",
                "iteration",
                "sourceId",
                "versionId",
                "contentHash"
        )) {
            invalidBatches.add(List.of(mutate(valid, field)));
        }
        for (List<AgentRuntimeEvidenceRecord> batch : invalidBatches) {
            when(query.evidenceForSelection(call, List.of(evidenceId))).thenReturn(Mono.just(batch));
            assertLineageFailure(coordinator, sourceSearch, validObservation, call, 4);
        }
        when(query.evidenceForSelection(call, List.of(evidenceId)))
                .thenReturn(Mono.error(new IllegalStateException("database unavailable")));
        StepVerifier.create(coordinator.persistObservation(
                        sourceSearch,
                        state(call, true),
                        validObservation,
                        call,
                        4
                ))
                .assertNext(value -> assertFailure(value, "EVIDENCE_LEDGER_UNAVAILABLE"))
                .verifyComplete();
    }

    @Test
    void precommittedRegistryEvidenceRejectsInvalidIdsAndSourceCoordinates() {
        AgentWorkflowProperties properties = properties(true);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                append,
                query,
                mock(AgentRuntimeGroundedFinalGate.class)
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        SourceHandle source = source();
        AgentRuntimeDecision sourceRead = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_READ,
                "source.read",
                Map.of(),
                "read"
        );
        UUID evidenceId = UUID.randomUUID();

        for (Object ids : List.of(
                List.of("invalid"),
                List.of(evidenceId, evidenceId),
                List.of("  ")
        )) {
            AgentRuntimeObservation observation = registryObservation(source, ids);
            assertLineageFailure(coordinator, sourceRead, observation, call, 0);
        }

        when(query.evidenceForSelection(call, List.of(evidenceId)))
                .thenReturn(Mono.just(List.of(record(evidenceId, call, 0, source, "chunk"))));
        List<Object> invalidSources = List.of(
                "not-a-map",
                Map.of("sourceId", "invalid", "versionId", source.versionId().toString(),
                        "contentHash", source.contentHash()),
                Map.of("sourceId", source.sourceId().toString(), "versionId", "invalid",
                        "contentHash", source.contentHash()),
                Map.of("sourceId", source.sourceId().toString(),
                        "versionId", source.versionId().toString(), "contentHash", "invalid")
        );
        for (Object invalidSource : invalidSources) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("sourceCount", 1);
            details.put("source", invalidSource);
            details.put("evidenceIds", List.of(evidenceId));
            assertLineageFailure(
                    coordinator,
                    sourceRead,
                    observation("SOURCE_READ", details),
                    call,
                    0
            );
        }

        AgentRuntimeObservation nonIterableIds = registryObservation(source, "not-a-list");
        StepVerifier.create(coordinator.persistObservation(
                        sourceRead,
                        state(call, true),
                        nonIterableIds,
                        call,
                        0
                ))
                .assertNext(value -> assertFailure(value, "UNVALIDATED_SOURCE_EVIDENCE"))
                .verifyComplete();
    }

    @Test
    void appendedBatchRejectsEveryPersistedLineageMismatchAndEmptyResult() {
        AgentWorkflowProperties properties = properties(true);
        EvidenceAppendPort append = mock(EvidenceAppendPort.class);
        EvidenceQueryPort query = mock(EvidenceQueryPort.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                append,
                query,
                mock(AgentRuntimeGroundedFinalGate.class)
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        SourceHandle source = source();
        AgentRuntimeDecision rag = AgentRuntimeDecision.callRag(Map.of(), "retrieve");
        AgentRuntimeState attached = coordinator.prepareExecution(rag, state(call, true), call);
        AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                attached,
                source,
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                0.8d,
                Map.of()
        );
        AgentRuntimeObservation observation = observation("CALL_RAG", Map.of("sourceCount", "1"));
        AgentRuntimeEvidenceRecord valid = record(UUID.randomUUID(), call, 0, source, "chunk");

        when(append.appendAuthorizedBatch(anyList())).thenReturn(Mono.just(List.of()));
        StepVerifier.create(coordinator.persistObservation(rag, attached, observation, call, 0))
                .assertNext(value -> assertFailure(value, "INVALID_EVIDENCE_LINEAGE"))
                .verifyComplete();

        when(append.appendAuthorizedBatch(anyList())).thenReturn(Mono.just(List.of(valid, valid)));
        StepVerifier.create(coordinator.persistObservation(rag, attached, observation, call, 0))
                .assertNext(value -> assertFailure(value, "INVALID_EVIDENCE_LINEAGE"))
                .verifyComplete();

        when(append.appendAuthorizedBatch(anyList()))
                .thenReturn(Mono.just(java.util.Collections.singletonList(null)));
        StepVerifier.create(coordinator.persistObservation(rag, attached, observation, call, 0))
                .assertNext(value -> assertFailure(value, "INVALID_EVIDENCE_LINEAGE"))
                .verifyComplete();

        for (String field : List.of(
                "runId",
                "sessionId",
                "branchId",
                "turnId",
                "toolCallId",
                "sourceId",
                "versionId",
                "contentHash",
                "chunkId"
        )) {
            when(append.appendAuthorizedBatch(anyList())).thenReturn(Mono.just(List.of(mutate(valid, field))));
            StepVerifier.create(coordinator.persistObservation(rag, attached, observation, call, 0))
                    .assertNext(value -> assertFailure(value, "INVALID_EVIDENCE_LINEAGE"))
                    .verifyComplete();
        }
    }

    @Test
    void evaluationDelegatesBothDefaultAndExplicitEvidenceSelections() {
        AgentWorkflowProperties properties = properties(true);
        AgentRuntimeGroundedFinalGate gate = mock(AgentRuntimeGroundedFinalGate.class);
        AgentRuntimeGroundedEvidenceCoordinator coordinator = coordinator(
                properties,
                mock(EvidenceAppendPort.class),
                mock(EvidenceQueryPort.class),
                gate
        );
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeState state = state(call, true);
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeGroundedFinalGate.Verdict verdict = mock(AgentRuntimeGroundedFinalGate.Verdict.class);
        when(gate.evaluate(state, List.of())).thenReturn(Mono.just(verdict));
        when(gate.evaluate(state, List.of(evidenceId))).thenReturn(Mono.just(verdict));

        StepVerifier.create(coordinator.evaluateFinal(state)).expectNext(verdict).verifyComplete();
        StepVerifier.create(coordinator.evaluateFinal(state, List.of(evidenceId)))
                .expectNext(verdict)
                .verifyComplete();
    }

    private AgentRuntimeGroundedEvidenceCoordinator coordinator(
            AgentWorkflowProperties properties,
            EvidenceAppendPort append,
            EvidenceQueryPort query,
            AgentRuntimeGroundedFinalGate gate
    ) {
        return new AgentRuntimeGroundedEvidenceCoordinator(properties, append, query, gate);
    }

    private AgentWorkflowProperties properties(boolean enabled) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(enabled);
        return properties;
    }

    private void assertLineageFailure(
            AgentRuntimeGroundedEvidenceCoordinator coordinator,
            AgentRuntimeDecision decision,
            AgentRuntimeObservation observation,
            AgentRuntimeCorrelationIds call,
            int iteration
    ) {
        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        state(call, true),
                        observation,
                        call,
                        iteration
                ))
                .assertNext(value -> assertFailure(value, "INVALID_EVIDENCE_LINEAGE"))
                .verifyComplete();
    }

    private void assertFailure(AgentRuntimeObservation observation, String code) {
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.details())
                .containsEntry("groundedEvidenceFailure", true)
                .containsEntry("failureCode", code)
                .containsEntry("retryable", true);
    }

    private AgentRuntimeObservation registryObservation(SourceHandle source, Object evidenceIds) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("sourceCount", 1);
        details.put("source", Map.of(
                "sourceId", source.sourceId().toString(),
                "versionId", source.versionId().toString(),
                "contentHash", source.contentHash().toUpperCase()
        ));
        details.put("evidenceIds", evidenceIds);
        return observation("SOURCE_SEARCH", details);
    }

    private AgentRuntimeObservation observation(String capability, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capability,
                AgentRuntimeObservation.Status.SUCCESS,
                "retrieved",
                details
        );
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation, boolean groundingRequired) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlation);
        if (groundingRequired) {
            payload.put(AgentRuntimeGroundedFinalGate.CONTEXT_GROUNDING_REQUIRED, true);
        }
        return new AgentRuntimeState(
                null,
                new AgentContext(correlation.sessionId(), "trace", payload),
                null,
                List.of(),
                0
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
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

    private SourceHandle source() {
        Instant created = Instant.now().minusSeconds(1);
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "guide.txt",
                List.of("guide"),
                "a".repeat(64),
                "text/plain",
                42,
                SourceLifecycleStatus.READY,
                null,
                null,
                created,
                created.plusMillis(1)
        );
    }

    private AgentRuntimeEvidenceRecord record(
            UUID evidenceId,
            AgentRuntimeCorrelationIds call,
            int iteration,
            AuthorizedSource source,
            String chunkId
    ) {
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                evidenceId,
                call.runId(),
                call.sessionId(),
                call.branchId(),
                call.turnId(),
                call.toolCallId(),
                iteration,
                source.sourceId(),
                source.versionId(),
                chunkId,
                source.contentHash(),
                "excerpt",
                AgentRuntimeEvidenceLedgerService.sha256("excerpt"),
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of(),
                recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
    }

    private AgentRuntimeEvidenceRecord mutate(AgentRuntimeEvidenceRecord value, String field) {
        UUID different = UUID.randomUUID();
        return new AgentRuntimeEvidenceRecord(
                field.equals("evidenceId") ? different : value.evidenceId(),
                field.equals("runId") ? different : value.runId(),
                field.equals("sessionId") ? different : value.sessionId(),
                field.equals("branchId") ? different : value.branchId(),
                field.equals("turnId") ? different : value.turnId(),
                field.equals("toolCallId") ? different : value.toolCallId(),
                field.equals("iteration") ? value.iteration() + 1 : value.iteration(),
                field.equals("sourceId") ? different : value.sourceId(),
                field.equals("versionId") ? different : value.versionId(),
                field.equals("chunkId") ? "different-chunk" : value.chunkId(),
                field.equals("contentHash") ? "b".repeat(64) : value.contentHash(),
                value.excerpt(),
                value.excerptHash(),
                value.retrievalMethod(),
                value.score(),
                value.metadata(),
                value.recordedAt(),
                value.groundingAssessment()
        );
    }
}
