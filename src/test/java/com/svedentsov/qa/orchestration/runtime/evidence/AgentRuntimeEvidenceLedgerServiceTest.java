package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeEvidenceLedgerServiceTest {

    @Mock
    private AgentRuntimeEvidenceRepository repository;

    @Test
    void appendUsesInjectedTimeAndIdentifierForReplayableEvidence() {
        Instant recordedAt = Instant.parse("2026-07-12T09:00:00Z");
        UUID evidenceId = UUID.fromString("6dd875f3-7f09-4b90-a606-b7e9cda921c8");
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                () -> recordedAt,
                namespace -> {
                    assertThat(namespace).isEqualTo("agent-runtime-evidence");
                    return evidenceId;
                });
        when(repository.append(any())).thenAnswer(invocation ->
                Mono.just(record(invocation.<AgentRuntimeEvidenceInsert>getArgument(0))));

        StepVerifier.create(service.appendAuthorized(readyHandle(), draft()))
                .assertNext(record -> {
                    assertThat(record.evidenceId()).isEqualTo(evidenceId);
                    assertThat(record.recordedAt()).isEqualTo(recordedAt);
                })
                .verifyComplete();
    }

    @Test
    void evidenceWriteParticipatesInTheLifecycleObservation() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(
                repository,
                null,
                Instant::now,
                ignored -> UUID.randomUUID(),
                new OrchestrationTelemetry(ObservationRegistry.create(), meters)
        );
        when(repository.append(any())).thenAnswer(invocation -> {
            AgentRuntimeEvidenceInsert insert = invocation.getArgument(0);
            return Mono.deferContextual(context -> {
                assertThat(context.hasKey(ObservationThreadLocalAccessor.KEY)).isTrue();
                return Mono.just(record(insert));
            });
        });

        StepVerifier.create(service.appendAuthorized(readyHandle(), draft()))
                .expectNextCount(1)
                .verifyComplete();

        assertThat(meters.get("orchestration_lifecycle_total")
                .tags("operation", "evidence_write", "outcome", "succeeded")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void derivesSourceVersionAndHashesOnlyFromAuthorizedReadyHandle() {
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(repository);
        SourceHandle handle = readyHandle();
        AgentRuntimeEvidenceDraft draft = draft();
        when(repository.append(any())).thenAnswer(invocation -> {
            AgentRuntimeEvidenceInsert insert = invocation.getArgument(0);
            return Mono.just(record(insert));
        });

        StepVerifier.create(service.appendAuthorized(handle, draft))
                .assertNext(record -> {
                    assertThat(record.sourceId()).isEqualTo(handle.sourceId());
                    assertThat(record.versionId()).isEqualTo(handle.versionId());
                    assertThat(record.contentHash()).isEqualTo(handle.contentHash());
                    assertThat(record.excerptHash())
                            .isEqualTo(AgentRuntimeEvidenceLedgerService.sha256(draft.excerpt()));
                })
                .verifyComplete();

        ArgumentCaptor<AgentRuntimeEvidenceInsert> insert = ArgumentCaptor.forClass(AgentRuntimeEvidenceInsert.class);
        verify(repository).append(insert.capture());
        assertThat(insert.getValue().sourceId()).isEqualTo(handle.sourceId());
        assertThat(insert.getValue().versionId()).isEqualTo(handle.versionId());
        assertThat(insert.getValue().metadata())
                .containsEntry("sourceDisplayName", handle.displayName())
                .containsEntry("query", "safe");
    }

    @Test
    void rejectsNonReadyHandleBeforeRepositoryWrite() {
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(repository);
        SourceHandle ready = readyHandle();
        SourceHandle notReady = new SourceHandle(
                ready.sourceId(), ready.versionId(), ready.displayName(), ready.aliases(),
                ready.contentHash(), ready.mimeType(), ready.size(), SourceLifecycleStatus.INDEXING,
                null, null, ready.createdAt(), null
        );

        StepVerifier.create(service.appendAuthorized(notReady, draft()))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("READY"))
                .verify();
    }

    @Test
    void reportsWhetherRunHasDurableEvidence() {
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(repository);
        UUID runId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord record = record(runId);
        when(repository.findByRun(runId)).thenReturn(Flux.just(record));

        StepVerifier.create(service.hasEvidenceForRun(runId))
                .expectNext(true)
                .verifyComplete();

        UUID emptyRunId = UUID.randomUUID();
        when(repository.findByRun(emptyRunId)).thenReturn(Flux.empty());
        StepVerifier.create(service.hasEvidenceForRun(emptyRunId))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    void linksAndReloadsCitationsInStableOrder() {
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(repository);
        UUID messageId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord first = recordFor(UUID.randomUUID(), 0);
        AgentRuntimeEvidenceRecord second = recordFor(UUID.randomUUID(), 1);
        AgentRuntimeCitation firstCitation = citation(messageId, first, 0);
        AgentRuntimeCitation secondCitation = citation(messageId, second, 1);
        when(repository.linkCitation(messageId, first.evidenceId(), 0)).thenReturn(Mono.just(firstCitation));
        when(repository.linkCitation(messageId, second.evidenceId(), 1)).thenReturn(Mono.just(secondCitation));
        when(repository.findCitations(messageId)).thenReturn(Flux.just(firstCitation, secondCitation));

        StepVerifier.create(service.linkCitations(messageId, List.of(first, second)))
                .expectNext(List.of(firstCitation, secondCitation))
                .verifyComplete();
        StepVerifier.create(service.citationsForMessage(messageId))
                .expectNext(firstCitation, secondCitation)
                .verifyComplete();
    }

    @Test
    void resolvesOnlySelectedEvidenceInManifestOrderAndExcludesDecoys() {
        AgentRuntimeEvidenceLedgerService service = new AgentRuntimeEvidenceLedgerService(repository);
        AgentRuntimeCorrelationIds correlation = correlation();
        AgentRuntimeEvidenceRecord first = recordForCoordinates(correlation, UUID.randomUUID(), 0);
        AgentRuntimeEvidenceRecord decoy = recordForCoordinates(correlation, UUID.randomUUID(), 1);
        AgentRuntimeEvidenceRecord second = recordForCoordinates(correlation, UUID.randomUUID(), 2);
        when(repository.findByCoordinates(
                correlation.runId(), correlation.sessionId(), correlation.branchId(), correlation.turnId()
        )).thenReturn(Flux.just(first, decoy, second));

        StepVerifier.create(service.evidenceForSelection(
                        correlation,
                        List.of(second.evidenceId(), first.evidenceId())
                ))
                .expectNext(List.of(second, first))
                .verifyComplete();

        UUID wrongCoordinateId = UUID.randomUUID();
        StepVerifier.create(service.evidenceForSelection(correlation, List.of(wrongCoordinateId)))
                .expectNext(List.of())
                .verifyComplete();
    }

    private SourceHandle readyHandle() {
        Instant created = Instant.now().minusSeconds(1);
        return new SourceHandle(
                UUID.randomUUID(), UUID.randomUUID(), "guide.txt", List.of("guide"),
                "a".repeat(64), "text/plain", 42, SourceLifecycleStatus.READY,
                null, null, created, created.plusMillis(1)
        );
    }

    private AgentRuntimeEvidenceDraft draft() {
        return new AgentRuntimeEvidenceDraft(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), 0, "chunk-1", "verifiable excerpt",
                EvidenceRetrievalMethod.FTS, 0.8d, Map.of("query", "safe")
        );
    }

    private AgentRuntimeEvidenceRecord record(UUID runId) {
        UUID sourceId = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                UUID.randomUUID(), runId, null, null, null, UUID.randomUUID(), 0,
                sourceId, versionId, "chunk", "a".repeat(64), "excerpt", "b".repeat(64),
                EvidenceRetrievalMethod.RAW, null, Map.of(), recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
    }

    private AgentRuntimeEvidenceRecord record(AgentRuntimeEvidenceInsert insert) {
        return new AgentRuntimeEvidenceRecord(
                insert.evidenceId(), insert.runId(), insert.sessionId(), insert.branchId(), insert.turnId(),
                insert.toolCallId(), insert.iteration(), insert.sourceId(), insert.versionId(), insert.chunkId(),
                insert.contentHash(), insert.excerpt(), insert.excerptHash(), insert.retrievalMethod(), insert.score(),
                insert.metadata(), insert.recordedAt(),
                GroundingAssessment.legacyUnknown(insert.recordedAt())
        );
    }

    private AgentRuntimeEvidenceRecord recordFor(UUID evidenceId, int iteration) {
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                evidenceId, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), iteration, UUID.randomUUID(), UUID.randomUUID(), "chunk-" + iteration,
                "a".repeat(64), "excerpt-" + iteration, "b".repeat(64), EvidenceRetrievalMethod.RAW,
                null, Map.of(), recordedAt, GroundingAssessment.legacyUnknown(recordedAt)
        );
    }

    private AgentRuntimeEvidenceRecord recordForCoordinates(
            AgentRuntimeCorrelationIds correlation,
            UUID evidenceId,
            int iteration
    ) {
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                evidenceId, correlation.runId(), correlation.sessionId(), correlation.branchId(),
                correlation.turnId(), UUID.randomUUID(), iteration, UUID.randomUUID(), UUID.randomUUID(),
                "chunk-" + iteration, "a".repeat(64), "excerpt-" + iteration, "b".repeat(64),
                EvidenceRetrievalMethod.RAW, null, Map.of(), recordedAt,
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

    private AgentRuntimeCitation citation(
            UUID messageId,
            AgentRuntimeEvidenceRecord record,
            int ordinal
    ) {
        return new AgentRuntimeCitation(
                UUID.randomUUID(), messageId, ordinal, record.evidenceId(), record.sourceId(),
                record.versionId(), record.chunkId(), record.contentHash(), record.excerpt()
        );
    }
}
