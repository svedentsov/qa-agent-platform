package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingComparisonScope;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingValueType;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeEvidenceLedgerServiceBoundaryTest {

    private static final Instant NOW = Instant.parse("2026-07-14T12:00:00Z");

    @Test
    void constructorAndBatchBoundariesFailBeforeWriting() {
        AgentRuntimeEvidenceRepository repository = mock(AgentRuntimeEvidenceRepository.class);
        assertThatNullPointerException().isThrownBy(() -> service(null));
        assertThatNullPointerException().isThrownBy(() -> new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                null,
                ignored -> UUID.randomUUID(),
                OrchestrationTelemetry.noop()
        ));
        assertThatNullPointerException().isThrownBy(() -> new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                () -> NOW,
                null,
                OrchestrationTelemetry.noop()
        ));
        assertThatNullPointerException().isThrownBy(() -> new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                () -> NOW,
                ignored -> UUID.randomUUID(),
                null
        ));

        AgentRuntimeEvidenceLedgerService service = service(repository);
        StepVerifier.create(service.appendAuthorizedBatch(null))
                .expectError(NullPointerException.class)
                .verify();
        StepVerifier.create(service.appendAuthorizedBatch(List.of()))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.appendAuthorizedBatch(java.util.Collections.singletonList(null)))
                .expectError(NullPointerException.class)
                .verify();

        SourceHandle ready = source(SourceLifecycleStatus.READY);
        for (SourceLifecycleStatus status : List.of(
                SourceLifecycleStatus.UPLOADED,
                SourceLifecycleStatus.EXTRACTING,
                SourceLifecycleStatus.INDEXING,
                SourceLifecycleStatus.DELETED
        )) {
            StepVerifier.create(service.appendAuthorized(source(status), draft(null)))
                    .expectError(IllegalArgumentException.class)
                    .verify();
        }
        when(repository.append(any())).thenReturn(Mono.empty());
        StepVerifier.create(service.appendAuthorized(ready, draft(null)))
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    void appendRejectsEmptyAndEveryMismatchedPersistedRecordField() {
        AgentRuntimeEvidenceRepository repository = mock(AgentRuntimeEvidenceRepository.class);
        AgentRuntimeEvidenceLedgerService service = service(repository);
        SourceHandle source = source(SourceLifecycleStatus.READY);
        AgentRuntimeEvidenceDraft draft = draft(Map.of("query", "safe"));

        when(repository.append(any())).thenReturn(Mono.empty());
        StepVerifier.create(service.appendAuthorized(source, draft))
                .expectError(IllegalStateException.class)
                .verify();

        for (String field : List.of(
                "runId",
                "sessionId",
                "branchId",
                "turnId",
                "toolCallId",
                "iteration",
                "sourceId",
                "versionId",
                "chunkId",
                "contentHash",
                "excerpt",
                "excerptHash",
                "retrievalMethod",
                "score",
                "metadata"
        )) {
            doAnswer(invocation -> {
                AgentRuntimeEvidenceInsert insert = invocation.getArgument(0);
                return Mono.just(mutate(record(insert), field));
            }).when(repository).append(any());
            StepVerifier.create(service.appendAuthorized(source, draft))
                    .expectError(EvidenceIdempotencyConflictException.class)
                    .verify();
        }
    }

    @Test
    void structuredClaimsArePersistedReloadedAndValidatedAsOneBatch() {
        AgentRuntimeEvidenceRepository repository = mock(AgentRuntimeEvidenceRepository.class);
        AgentRuntimeEvidenceLedgerService service = service(repository);
        SourceHandle source = source(SourceLifecycleStatus.READY);
        AgentRuntimeEvidenceDraft draft = draft(null);
        GroundingClaim claim = GroundingClaim.normalize(
                GroundingComparisonScope.SOURCE_VERSION,
                GroundingValueType.TEXT,
                "release_status",
                "ready"
        );
        when(repository.append(any())).thenAnswer(invocation ->
                Mono.just(record(invocation.<AgentRuntimeEvidenceInsert>getArgument(0))));
        when(repository.appendStructuredClaims(any(), anyList())).thenReturn(Mono.empty());
        when(repository.findById(any())).thenAnswer(invocation -> Mono.empty());

        AgentRuntimeAuthorizedEvidenceAppend append = new AgentRuntimeAuthorizedEvidenceAppend(
                source,
                draft,
                List.of(claim)
        );
        StepVerifier.create(service.appendAuthorizedBatch(List.of(append)))
                .expectError(IllegalStateException.class)
                .verify();

        when(repository.findById(any())).thenAnswer(invocation -> {
            UUID evidenceId = invocation.getArgument(0);
            AgentRuntimeEvidenceInsert insert = new AgentRuntimeEvidenceInsert(
                    evidenceId,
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
                    Map.of("sourceDisplayName", source.displayName()),
                    NOW
            );
            return Mono.just(record(insert));
        });
        StepVerifier.create(service.appendAuthorizedBatch(List.of(append)))
                .expectNextCount(1)
                .verifyComplete();
        verify(repository, times(2)).appendStructuredClaims(any(), anyList());
    }

    @Test
    void queryAndManifestNormalizationRejectNullsDuplicatesAndMissingSelections() {
        AgentRuntimeEvidenceRepository repository = mock(AgentRuntimeEvidenceRepository.class);
        AgentRuntimeEvidenceLedgerService service = service(repository);
        AgentRuntimeCorrelationIds correlation = correlation();

        assertThatNullPointerException().isThrownBy(() -> service.evidenceForRun(null));
        assertThatNullPointerException().isThrownBy(() -> service.hasEvidenceForRun((UUID) null));
        assertThatNullPointerException().isThrownBy(() ->
                service.hasEvidenceForRun((AgentRuntimeCorrelationIds) null));
        StepVerifier.create(service.evidenceForSelection(null, List.of(UUID.randomUUID())))
                .expectError(NullPointerException.class)
                .verify();
        StepVerifier.create(service.evidenceForSelection(correlation, null))
                .expectNext(List.of())
                .verifyComplete();

        UUID duplicate = UUID.randomUUID();
        StepVerifier.create(service.evidenceForSelection(correlation, List.of(duplicate, duplicate)))
                .expectError(IllegalArgumentException.class)
                .verify();
        StepVerifier.create(service.evidenceForSelection(
                        correlation,
                        java.util.Collections.singletonList(null)
                ))
                .expectError(NullPointerException.class)
                .verify();

        when(repository.findByCoordinates(
                correlation.runId(),
                correlation.sessionId(),
                correlation.branchId(),
                correlation.turnId()
        )).thenReturn(Flux.empty());
        StepVerifier.create(service.linkSelectedCitations(
                        UUID.randomUUID(),
                        correlation,
                        List.of(UUID.randomUUID())
                ))
                .expectError(IllegalArgumentException.class)
                .verify();
    }

    @Test
    void citationBoundariesHandleEmptyDuplicateAndDeduplicatedMessageInputs() {
        AgentRuntimeEvidenceRepository repository = mock(AgentRuntimeEvidenceRepository.class);
        AgentRuntimeEvidenceLedgerService service = service(repository);
        UUID messageId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord evidence = record(UUID.randomUUID());

        StepVerifier.create(service.linkCitations(messageId, null))
                .expectNext(List.of())
                .verifyComplete();
        assertThatNullPointerException().isThrownBy(() ->
                service.linkCitations(null, List.of(evidence)));
        assertThatNullPointerException().isThrownBy(() -> service.linkCitations(
                messageId,
                java.util.Collections.singletonList(null)
        ));
        org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(() ->
                service.linkCitations(messageId, List.of(evidence, evidence)));

        when(repository.findCitations(List.of())).thenReturn(Flux.empty());
        StepVerifier.create(service.citationsForMessages(null)).verifyComplete();
        StepVerifier.create(service.citationsForMessages(List.of())).verifyComplete();

        UUID second = UUID.randomUUID();
        when(repository.findCitations(List.of(messageId, second))).thenReturn(Flux.empty());
        StepVerifier.create(service.citationsForMessages(List.of(messageId, second, messageId)))
                .verifyComplete();
        assertThatNullPointerException().isThrownBy(() -> service.citationsForMessages(
                java.util.Collections.singletonList(null)
        ));
        assertThatNullPointerException().isThrownBy(() -> service.citationsForMessage(null));
    }

    private AgentRuntimeEvidenceLedgerService service(AgentRuntimeEvidenceRepository repository) {
        return new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                () -> NOW,
                ignored -> UUID.randomUUID(),
                OrchestrationTelemetry.noop()
        );
    }

    private SourceHandle source(SourceLifecycleStatus status) {
        return new SourceHandle(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "guide.txt",
                List.of("guide"),
                "a".repeat(64),
                "text/plain",
                42,
                status,
                null,
                null,
                NOW.minusSeconds(1),
                status == SourceLifecycleStatus.READY ? NOW : null
        );
    }

    private AgentRuntimeEvidenceDraft draft(Map<String, Object> metadata) {
        return new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                2,
                "chunk",
                "excerpt",
                EvidenceRetrievalMethod.FTS,
                0.8d,
                metadata
        );
    }

    private AgentRuntimeEvidenceRecord record(AgentRuntimeEvidenceInsert insert) {
        return new AgentRuntimeEvidenceRecord(
                insert.evidenceId(),
                insert.runId(),
                insert.sessionId(),
                insert.branchId(),
                insert.turnId(),
                insert.toolCallId(),
                insert.iteration(),
                insert.sourceId(),
                insert.versionId(),
                insert.chunkId(),
                insert.contentHash(),
                insert.excerpt(),
                insert.excerptHash(),
                insert.retrievalMethod(),
                insert.score(),
                insert.metadata(),
                insert.recordedAt(),
                GroundingAssessment.legacyUnknown(insert.recordedAt())
        );
    }

    private AgentRuntimeEvidenceRecord record(UUID evidenceId) {
        return new AgentRuntimeEvidenceRecord(
                evidenceId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                0,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "chunk",
                "a".repeat(64),
                "excerpt",
                "b".repeat(64),
                EvidenceRetrievalMethod.FTS,
                0.8d,
                Map.of(),
                NOW,
                GroundingAssessment.legacyUnknown(NOW)
        );
    }

    private AgentRuntimeEvidenceRecord mutate(AgentRuntimeEvidenceRecord value, String field) {
        UUID different = UUID.randomUUID();
        return new AgentRuntimeEvidenceRecord(
                value.evidenceId(),
                field.equals("runId") ? different : value.runId(),
                field.equals("sessionId") ? different : value.sessionId(),
                field.equals("branchId") ? different : value.branchId(),
                field.equals("turnId") ? different : value.turnId(),
                field.equals("toolCallId") ? different : value.toolCallId(),
                field.equals("iteration") ? value.iteration() + 1 : value.iteration(),
                field.equals("sourceId") ? different : value.sourceId(),
                field.equals("versionId") ? different : value.versionId(),
                field.equals("chunkId") ? "different" : value.chunkId(),
                field.equals("contentHash") ? "c".repeat(64) : value.contentHash(),
                field.equals("excerpt") ? "different" : value.excerpt(),
                field.equals("excerptHash") ? "d".repeat(64) : value.excerptHash(),
                field.equals("retrievalMethod") ? EvidenceRetrievalMethod.RAW : value.retrievalMethod(),
                field.equals("score") ? 0.1d : value.score(),
                field.equals("metadata") ? Map.of("different", true) : value.metadata(),
                value.recordedAt(),
                value.groundingAssessment()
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
}
