package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeGroundedEvidenceCoordinatorTest {

    @Mock
    private AgentRuntimeEvidenceLedgerService ledger;

    private AgentWorkflowProperties properties;
    private AgentRuntimeGroundedEvidenceCoordinator coordinator;

    @BeforeEach
    void setUp() {
        properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(true);
        coordinator = new AgentRuntimeGroundedEvidenceCoordinator(
                properties,
                ledger,
                new AgentRuntimeGroundedFinalGate(properties, ledger)
        );
    }

    @Test
    void commitsValidatedEvidenceBeforePreservingSuccessfulObservation() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(
                Map.of("query", "read the file"),
                "retrieve"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, true),
                call
        );
        SourceHandle source = readySource();
        AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                executionState,
                source,
                "chunk-1",
                "authoritative excerpt",
                EvidenceRetrievalMethod.FTS,
                0.8d,
                Map.of("safe", "metadata")
        );
        AgentRuntimeObservation observation = successObservation(1, "RAG_ANSWER");
        AtomicReference<UUID> committedEvidenceId = new AtomicReference<>();
        when(ledger.appendAuthorizedBatch(anyList())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            List<AgentRuntimeEvidenceRecord> records = batch.stream().map(this::record).toList();
            committedEvidenceId.set(records.getFirst().evidenceId());
            return Mono.just(records);
        });

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        observation,
                        call,
                        3
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry(
                                    AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED,
                                    true
                            )
                            .containsEntry("durableEvidenceCount", 1)
                            .containsEntry(
                                    AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                                    List.of(committedEvidenceId.get().toString())
                            );
                })
                .verifyComplete();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentRuntimeAuthorizedEvidenceAppend>> captor =
                ArgumentCaptor.forClass(List.class);
        verify(ledger).appendAuthorizedBatch(captor.capture());
        AgentRuntimeAuthorizedEvidenceAppend append = captor.getValue().getFirst();
        assertThat(append.authorizedSource()).isEqualTo(source);
        assertThat(append.draft())
                .extracting(
                        AgentRuntimeEvidenceDraft::runId,
                        AgentRuntimeEvidenceDraft::sessionId,
                        AgentRuntimeEvidenceDraft::branchId,
                        AgentRuntimeEvidenceDraft::turnId,
                        AgentRuntimeEvidenceDraft::toolCallId,
                        AgentRuntimeEvidenceDraft::iteration
                )
                .containsExactly(
                        call.runId(),
                        call.sessionId(),
                        call.branchId(),
                        call.turnId(),
                        call.toolCallId(),
                        3
                );
    }

    @Test
    void sourceCountZeroIsFailureAndNeverEvidence() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "read"), "read");
        AgentRuntimeState executionState = coordinator.prepareExecution(decision, state(call, true), call);

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        successObservation(0, "RAG_ANSWER"),
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(result.details()).containsEntry("failureCode", "NO_RELEVANT_CHUNK");
                })
                .verifyComplete();

        verify(ledger, never()).appendAuthorizedBatch(anyList());
    }

    @Test
    void adoptsEvidenceAlreadyCommittedByCoreSourceTool() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        SourceHandle source = readySource();
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.SOURCE_SEARCH,
                AgentRuntimeDecisionType.SOURCE_SEARCH.name(),
                Map.of("sourceId", source.sourceId().toString(), "query", "marker"),
                "search exact source"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, true),
                call
        );
        UUID evidenceId = UUID.randomUUID();
        Instant recordedAt = Instant.now();
        AgentRuntimeEvidenceRecord committed = new AgentRuntimeEvidenceRecord(
                evidenceId,
                call.runId(),
                call.sessionId(),
                call.branchId(),
                call.turnId(),
                call.toolCallId(),
                0,
                source.sourceId(),
                source.versionId(),
                "chunk-1",
                source.contentHash(),
                "marker excerpt",
                AgentRuntimeEvidenceLedgerService.sha256("marker excerpt"),
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of("sourceTool", "source_search"),
                recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "source_search",
                AgentRuntimeObservation.Status.SUCCESS,
                "Found source content and committed citation-ready evidence.",
                Map.of(
                        "sourceCount", 1,
                        "source", Map.of(
                                "sourceId", source.sourceId().toString(),
                                "versionId", source.versionId().toString(),
                                "contentHash", source.contentHash()
                        ),
                        "evidenceIds", List.of(evidenceId.toString())
                )
        );
        when(ledger.evidenceForSelection(call, List.of(evidenceId)))
                .thenReturn(Mono.just(List.of(committed)));

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        observation,
                        call,
                        0
                ))
                .assertNext(result -> assertThat(result)
                        .satisfies(value -> assertThat(value.status())
                                .isEqualTo(AgentRuntimeObservation.Status.SUCCESS))
                        .satisfies(value -> assertThat(value.details())
                                .containsEntry(
                                        AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED,
                                        true
                                )
                                .containsEntry("durableEvidenceCount", 1)
                                .containsEntry(
                                        AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                                        List.of(evidenceId.toString())
                                )))
                .verifyComplete();

        verify(ledger, never()).appendAuthorizedBatch(anyList());
    }

    @Test
    void deterministicSourceCompletionRejectsEvidenceFromDifferentRuntimeCoordinates() {
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeObservation sourceSearch = new AgentRuntimeObservation(
                "source_search",
                AgentRuntimeObservation.Status.SUCCESS,
                "Found source content and committed citation-ready evidence.",
                Map.of(
                        AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true,
                        AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS,
                        List.of(evidenceId.toString())
                )
        );
        AgentRuntimeState base = state(correlation, true);
        AgentRuntimeState sourceState = new AgentRuntimeState(
                base.request(),
                base.context(),
                base.catalog(),
                List.of(sourceSearch),
                1
        );
        Instant recordedAt = Instant.now();
        AgentRuntimeEvidenceRecord wrongRun = new AgentRuntimeEvidenceRecord(
                evidenceId,
                UUID.randomUUID(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId(),
                UUID.randomUUID(),
                0,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "chunk-1",
                "a".repeat(64),
                "UNIQUE_TOKEN=AM_E2E_FINAL_20260718_2007",
                "b".repeat(64),
                EvidenceRetrievalMethod.FTS,
                0.9d,
                Map.of(),
                recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
        when(ledger.evidenceForSelection(correlation, List.of(evidenceId)))
                .thenReturn(Mono.just(List.of(wrongRun)));

        StepVerifier.create(coordinator.validatedSourceCompletionEvidence(sourceState))
                .expectNext(List.of())
                .verifyComplete();
    }

    @Test
    void ledgerWriteErrorAndWrongPersistedLineageFailClosed() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "read"), "read");
        AgentRuntimeState executionState = coordinator.prepareExecution(decision, state(call, true), call);
        AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                executionState,
                readySource(),
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of()
        );
        when(ledger.appendAuthorizedBatch(anyList()))
                .thenReturn(Mono.error(new IllegalStateException("db unavailable")));

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        successObservation(1, "RAG_ANSWER"),
                        call,
                        0
                ))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("failureCode", "EVIDENCE_LEDGER_UNAVAILABLE"))
                .verifyComplete();

        when(ledger.appendAuthorizedBatch(anyList())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            AgentRuntimeEvidenceRecord valid = record(batch.getFirst());
            AgentRuntimeEvidenceRecord wrong = new AgentRuntimeEvidenceRecord(
                    valid.evidenceId(),
                    UUID.randomUUID(),
                    valid.sessionId(),
                    valid.branchId(),
                    valid.turnId(),
                    UUID.randomUUID(),
                    valid.iteration(),
                    UUID.randomUUID(),
                    valid.versionId(),
                    valid.chunkId(),
                    valid.contentHash(),
                    valid.excerpt(),
                    valid.excerptHash(),
                    valid.retrievalMethod(),
                    valid.score(),
                    valid.metadata(),
                    valid.recordedAt(),
                    valid.groundingAssessment()
            );
            return Mono.just(List.of(wrong));
        });

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        successObservation(1, "RAG_ANSWER"),
                        call,
                        0
                ))
                .assertNext(result -> assertThat(result.details())
                        .containsEntry("failureCode", "INVALID_EVIDENCE_LINEAGE"))
                .verifyComplete();
    }

    @Test
    void exactTmsReadPreparesCollectorWhenGlobalGroundingRolloutIsDisabled() {
        properties.setGroundedFinalGateEnabled(false);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(
                Map.of(
                        "domain", "TMS",
                        "intent", "read_test_case",
                        "testCaseId", UUID.randomUUID().toString(),
                        "policyOverride", "EXACT_TMS_TEST_CASE_READ_BEFORE_MODEL_PLANNING"
                ),
                "read exact TMS case"
        );

        AgentRuntimeState prepared = coordinator.prepareExecution(
                decision,
                state(call, false),
                call
        );

        assertThat(AgentRuntimeValidatedEvidenceCollector.from(prepared)).isNotNull();
    }

    @Test
    void tmsWithoutRegistryLineageFailsClosed() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(
                Map.of("query", "list TMS cases"),
                "read TMS"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, false),
                call
        );
        AgentRuntimeObservation tms = successObservation(2, "TMS_TEST_CASE_TITLE_LOOKUP");

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        tms,
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(result.details()).doesNotContainKeys(
                            AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED,
                            "durableEvidenceCount",
                            AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS
                    ).containsEntry("failureCode", "UNVALIDATED_SOURCE_EVIDENCE");
                })
                .verifyComplete();

        verify(ledger, never()).appendAuthorizedBatch(anyList());
    }

    @Test
    void tmsWithSourceRegistryLineageIsLedgered() {
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(
                Map.of("query", "list TMS cases"),
                "read TMS"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, false),
                call
        );
        SourceHandle source = readySource();
        AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                executionState,
                source,
                "tms-title-lookup",
                "Checkout happy path",
                EvidenceRetrievalMethod.FTS,
                null,
                Map.of("validatedBy", "SOURCE_REGISTRY", "retrievalPath", "TMS")
        );
        when(ledger.appendAuthorizedBatch(anyList())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(batch.stream().map(this::record).toList());
        });

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        successObservation(1, "TMS_TEST_CASE_TITLE_LOOKUP"),
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry(
                                    AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED,
                                    true
                            )
                            .containsEntry("durableEvidenceCount", 1);
                })
                .verifyComplete();

        verify(ledger).appendAuthorizedBatch(anyList());
    }

    @Test
    void deterministicTmsReadCannotBypassLedgerWhenGlobalRolloutFlagIsDisabled() {
        properties.setGroundedFinalGateEnabled(false);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.deterministicCommand(
                Map.of("domain", "TMS", "intent", "LIST", "targetType", "testCase"),
                "list TMS cases"
        );
        AgentRuntimeObservation tms = new AgentRuntimeObservation(
                "DETERMINISTIC_COMMAND",
                AgentRuntimeObservation.Status.SUCCESS,
                "Checkout happy path",
                Map.of(
                        "evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP",
                        "sourceCount", 1,
                        "terminalAnswer", true
                )
        );

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        state(call, false),
                        tms,
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(result.details())
                            .containsEntry("failureCode", "UNVALIDATED_SOURCE_EVIDENCE")
                            .doesNotContainKey(
                                    AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED
                            );
                })
                .verifyComplete();

        verify(ledger, never()).appendAuthorizedBatch(anyList());
    }

    @Test
    void deterministicTmsReadPreparesCollectorAndCommitsAuthorizedSnapshot() {
        properties.setGroundedFinalGateEnabled(false);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.deterministicCommand(
                Map.of("domain", "TMS", "intent", "LIST", "targetType", "testCase"),
                "list TMS cases"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, false),
                call
        );
        SourceHandle source = readySource();
        assertThat(AgentRuntimeValidatedEvidenceCollector.recordAuthorized(
                executionState,
                source,
                "tms-title-lookup",
                "Checkout happy path",
                EvidenceRetrievalMethod.RAW,
                null,
                Map.of("validatedBy", "TMS_SOURCE_REGISTRY", "retrievalPath", "DETERMINISTIC_COMMAND")
        )).isTrue();
        when(ledger.appendAuthorizedBatch(anyList())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(batch.stream().map(this::record).toList());
        });

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        new AgentRuntimeObservation(
                                "DETERMINISTIC_COMMAND",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Checkout happy path",
                                Map.of(
                                        "evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP",
                                        "sourceCount", 1,
                                        "terminalAnswer", true
                                )
                        ),
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(result.details())
                            .containsEntry(
                                    AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED,
                                    true
                            )
                            .containsEntry("durableEvidenceCount", 1);
                })
                .verifyComplete();

        verify(ledger).appendAuthorizedBatch(anyList());
    }

    @Test
    void emptyDeterministicTmsReadTerminatesWithoutFallingThroughToAnotherAgent() {
        properties.setGroundedFinalGateEnabled(false);
        AgentRuntimeCorrelationIds call = correlation().withNewToolCallId();
        AgentRuntimeDecision decision = AgentRuntimeDecision.deterministicCommand(
                Map.of("domain", "TMS", "intent", "LIST", "targetType", "testCase"),
                "list TMS cases"
        );
        AgentRuntimeState executionState = coordinator.prepareExecution(
                decision,
                state(call, false),
                call
        );

        StepVerifier.create(coordinator.persistObservation(
                        decision,
                        executionState,
                        new AgentRuntimeObservation(
                                "DETERMINISTIC_COMMAND",
                                AgentRuntimeObservation.Status.SUCCESS,
                                "Не нашёл существующих test-case по запросу.",
                                Map.of(
                                        "evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP",
                                        "sourceCount", 0,
                                        "terminalAnswer", true
                                )
                        ),
                        call,
                        0
                ))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(result.summary())
                            .isEqualTo("Не нашёл существующих test-case по запросу.");
                    assertThat(result.details())
                            .containsEntry("failureCode", "NO_RELEVANT_CHUNK")
                            .containsEntry("retryable", false)
                            .containsEntry("terminalAnswer", true)
                            .containsEntry(
                                    "terminalAnswerReason",
                                    "DETERMINISTIC_TMS_LOOKUP_NO_RESULTS"
                            );
                })
                .verifyComplete();

        verify(ledger, never()).appendAuthorizedBatch(anyList());
    }

    private AgentRuntimeObservation successObservation(int sourceCount, String evidenceType) {
        return new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "retrieved",
                Map.of(
                        "sourceCount", sourceCount,
                        "evidenceType", evidenceType
                )
        );
    }

    private AgentRuntimeState state(AgentRuntimeCorrelationIds correlation, boolean groundingRequired) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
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

    private AgentRuntimeEvidenceRecord record(AgentRuntimeAuthorizedEvidenceAppend append) {
        AgentRuntimeEvidenceDraft draft = append.draft();
        AuthorizedSource source = append.authorizedSource();
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                UUID.randomUUID(),
                draft.runId(),
                draft.sessionId(),
                draft.branchId(),
                draft.turnId(),
                draft.toolCallId(),
                draft.iteration(),
                source.sourceId(),
                source.versionId(),
                draft.chunkId(),
                source.contentHash(),
                draft.excerpt(),
                AgentRuntimeEvidenceLedgerService.sha256(draft.excerpt()),
                draft.retrievalMethod(),
                draft.score(),
                draft.metadata(),
                recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
    }

    private AgentRuntimeCorrelationIds correlation() {
        UUID sessionId = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                        new AgentRuntimeCorrelationIds.SessionId(sessionId),
                        new AgentRuntimeCorrelationIds.BranchId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                ),
                new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                null,
                null
        );
    }

    private SourceHandle readySource() {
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
}
