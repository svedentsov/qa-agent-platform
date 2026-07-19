package com.svedentsov.qa.orchestration.runtime.source.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeAuthorizedEvidenceAppend;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceDraft;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceLedgerService;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeEvidenceRecord;
import com.svedentsov.qa.orchestration.runtime.evidence.EvidenceRetrievalMethod;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.runtime.source.SourceToolRegistryService;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SourceToolRuntimeServiceTest {

    private SourceToolRegistryService registry;
    private SourceToolContentRepository content;
    private AgentRuntimeEvidenceLedgerService ledger;
    private SourceToolRuntimeService service;
    private AgentRuntimeCorrelationIds correlation;
    private AgentRuntimeState state;
    private SourceHandle source;
    private RequestIdentity identity;

    @BeforeEach
    void setUp() {
        registry = mock(SourceToolRegistryService.class);
        content = mock(SourceToolContentRepository.class);
        ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        service = new SourceToolRuntimeService(registry, content, ledger, new ObjectMapper());
        correlation = correlation();
        state = state(correlation);
        source = readySource();
        identity = new RequestIdentity(
                "alice@example.test", "alice-id", List.of(), List.of(), List.of(), List.of()
        );
    }

    @Test
    void sourceReadReturnsOnlyAfterExactEvidenceWasCommitted() {
        SourceToolContentRepository.RawSlice slice = new SourceToolContentRepository.RawSlice(
                "raw:0:25", "The immutable answer is 73.", 0, 25, 25, 27
        );
        when(registry.resolve(eq(correlation), any())).thenReturn(Mono.just(source));
        when(content.readRaw(eq(correlation), eq(identity), eq(source), eq(0), anyInt(), eq(1024)))
                .thenReturn(Mono.just(slice));
        when(ledger.appendAuthorized(eq(source), any())).thenAnswer(invocation -> {
            AgentRuntimeEvidenceDraft draft = invocation.getArgument(1);
            return Mono.just(record(source, draft));
        });

        AgentRuntimeObservation observation = service.execute(
                        SourceToolName.SOURCE_READ,
                        Map.of("maxBytes", 1024, "maxTokens", 128),
                        state
                )
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity))
                .block();

        assertThat(observation).isNotNull();
        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.details()).containsEntry("sourceCount", 1);
        assertThat(observation.messageContent())
                .contains("The immutable answer is 73.")
                .contains("evidenceIds")
                .doesNotContain("owner", "storageUri", "file://");

        ArgumentCaptor<AgentRuntimeEvidenceDraft> draft = ArgumentCaptor.forClass(AgentRuntimeEvidenceDraft.class);
        verify(ledger).appendAuthorized(eq(source), draft.capture());
        assertThat(draft.getValue())
                .extracting(
                        AgentRuntimeEvidenceDraft::runId,
                        AgentRuntimeEvidenceDraft::sessionId,
                        AgentRuntimeEvidenceDraft::branchId,
                        AgentRuntimeEvidenceDraft::turnId,
                        AgentRuntimeEvidenceDraft::toolCallId,
                        AgentRuntimeEvidenceDraft::chunkId,
                        AgentRuntimeEvidenceDraft::retrievalMethod
                )
                .containsExactly(
                        correlation.runId(), correlation.sessionId(), correlation.branchId(),
                        correlation.turnId(), correlation.toolCallId(), "raw:0:25",
                        EvidenceRetrievalMethod.SOURCE_READ
                );
    }

    @Test
    void sourceSearchCommitsAllHitsAsOneBatchAndReturnsCommittedIdsInOrder() {
        List<SourceToolContentRepository.SearchHit> hits = List.of(
                new SourceToolContentRepository.SearchHit(
                        "chunk-1", "first relevant fact", EvidenceRetrievalMethod.FTS, 0.9, null
                ),
                new SourceToolContentRepository.SearchHit(
                        "chunk-2", "second relevant fact", EvidenceRetrievalMethod.FTS, 0.8, null
                )
        );
        when(registry.resolve(eq(correlation), any())).thenReturn(Mono.just(source));
        when(content.searchFts(eq(correlation), eq(identity), eq(source), eq("relevant"), eq(2), anyInt(), anyInt()))
                .thenReturn(Mono.just(hits));
        when(ledger.appendAuthorizedBatch(any())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(batch.stream()
                    .map(item -> record(item.authorizedSource(), item.draft()))
                    .toList());
        });

        AgentRuntimeObservation observation = service.execute(
                        SourceToolName.SOURCE_SEARCH,
                        Map.of(
                                "query", "relevant",
                                "method", "FTS",
                                "limit", 2,
                                "maxBytes", 2048,
                                "maxTokens", 256
                        ),
                        state
                )
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity))
                .block();

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
        assertThat(observation.messageContent())
                .contains("chunk-1", "chunk-2", "evidenceIds", "FTS")
                .doesNotContain("source_owner_id", "storage_uri");
        ArgumentCaptor<List<AgentRuntimeAuthorizedEvidenceAppend>> batch = ArgumentCaptor.forClass(List.class);
        verify(ledger).appendAuthorizedBatch(batch.capture());
        assertThat(batch.getValue()).hasSize(2);
        assertThat(batch.getValue())
                .extracting(item -> item.draft().chunkId())
                .containsExactly("chunk-1", "chunk-2");
    }

    @Test
    void noRelevantChunkAndInvalidArgumentsNeverReportSuccessOrAppendEvidence() {
        when(registry.resolve(eq(correlation), any())).thenReturn(Mono.just(source));
        when(content.searchFts(any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(Mono.just(List.of()));

        AgentRuntimeObservation noRelevant = service.execute(
                        SourceToolName.SOURCE_SEARCH,
                        Map.of(
                                "query", "absent",
                                "method", "FTS",
                                "limit", 1,
                                "maxBytes", 100,
                                "maxTokens", 20
                        ),
                        state
                )
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity))
                .block();
        AgentRuntimeObservation invalid = service.execute(
                SourceToolName.SOURCE_READ,
                Map.of("maxBytes", 10, "maxTokens", 10, "path", "C:/secret.txt"),
                state
        ).block();

        assertThat(noRelevant.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(noRelevant.details())
                .containsEntry("code", "NO_RELEVANT_CHUNK")
                .containsEntry("sourceCount", 0);
        assertThat(invalid.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(invalid.details())
                .containsEntry("code", "INVALID_ARGUMENTS")
                .containsEntry("repairable", true);
        assertThat(invalid.messageContent()).doesNotContain("C:/secret.txt");
        verify(ledger, never()).appendAuthorizedBatch(any());
        verify(ledger, never()).appendAuthorized(any(), any());
    }

    @Test
    void correlationWithoutToolCallFailsClosed() {
        AgentRuntimeCorrelationIds missingToolCall = correlation.withoutToolCallId();
        AgentRuntimeObservation observation = service.execute(
                SourceToolName.SOURCE_RESOLVE,
                Map.of(),
                state(missingToolCall)
        ).block();

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.details())
                .containsEntry("code", "CORRELATION_REQUIRED")
                .containsEntry("sourceCount", 0);
        verify(registry, never()).resolve(any(), any());
    }

    private static AgentRuntimeState state(AgentRuntimeCorrelationIds ids) {
        return new AgentRuntimeState(
                null,
                new AgentContext(
                        ids.sessionId(),
                        "trace",
                        Map.of(AgentRuntimeCorrelationIds.CONTEXT_KEY, ids)
                ),
                null,
                List.of(),
                0
        );
    }

    private static AgentRuntimeCorrelationIds correlation() {
        UUID session = UUID.randomUUID();
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
                        new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                                new AgentRuntimeCorrelationIds.SessionId(session),
                                new AgentRuntimeCorrelationIds.BranchId(
                                        AgentRuntimeCorrelationIds.defaultBranchIdForSession(session)
                                ),
                                new AgentRuntimeCorrelationIds.TurnId(UUID.randomUUID())
                        ),
                        new AgentRuntimeCorrelationIds.TaskId(UUID.randomUUID()),
                        new AgentRuntimeCorrelationIds.RunId(UUID.randomUUID()),
                        null,
                        null
                )
                .withNewToolCallId();
    }

    private static SourceHandle readySource() {
        Instant created = Instant.parse("2026-07-10T00:00:00Z");
        return new SourceHandle(
                UUID.randomUUID(), UUID.randomUUID(), "guide.txt", List.of("guide"),
                "a".repeat(64), "text/plain", 100, SourceLifecycleStatus.READY,
                null, null, created, created.plusSeconds(1)
        );
    }

    private static AgentRuntimeEvidenceRecord record(
            AuthorizedSource source,
            AgentRuntimeEvidenceDraft draft
    ) {
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                UUID.randomUUID(), draft.runId(), draft.sessionId(), draft.branchId(), draft.turnId(),
                draft.toolCallId(), draft.iteration(), source.sourceId(), source.versionId(),
                draft.chunkId(), source.contentHash(), draft.excerpt(), "b".repeat(64),
                draft.retrievalMethod(), draft.score(), draft.metadata(), recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
    }
}
