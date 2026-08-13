package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceHandle;
import com.svedentsov.qa.orchestration.runtime.source.SourceLifecycleStatus;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DirectRagEvidenceCommitServiceTest {

    @Mock private SourceEvidenceResolution sourceResolution;
    @Mock private AgentRuntimeEvidenceLedgerService evidenceLedger;
    @Mock private OrchestrationIdSource idSource;

    private DirectRagEvidenceCommitService service;

    @BeforeEach
    void setUp() {
        service = new DirectRagEvidenceCommitService(sourceResolution, evidenceLedger, idSource);
    }

    @Test
    void agentRegistryTurnReauthorizesDeduplicatesAndAppendsAuthoritativeEvidence() {
        Fixture fixture = fixture();
        SourceCitation citation = new SourceCitation(
                fixture.source().displayName(),
                "Founded in 2005.",
                Map.of("file_id", fixture.fileId().toString()),
                "chunk-17",
                0.91f
        );
        when(idSource.next("direct-rag-run")).thenReturn(fixture.runId());
        when(idSource.next("direct-rag-tool-call")).thenReturn(fixture.toolCallId());
        when(sourceResolution.resolveForEvidence(any())).thenReturn(Mono.just(fixture.source()));
        when(evidenceLedger.appendAuthorizedBatch(any())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            AgentRuntimeEvidenceDraft draft = batch.getFirst().draft();
            return Mono.just(List.of(record(
                    fixture,
                    draft,
                    UUID.fromString("845ad3fb-c59f-49f6-9fdc-39dcd9f529f7")
            )));
        });

        StepVerifier.create(service.prepare(
                        fixture.accepted(),
                        fixture.taskId(),
                        List.of(citation, citation)
                ))
                .assertNext(prepared -> {
                    assertThat(prepared.correlation().runId()).isEqualTo(fixture.runId());
                    assertThat(prepared.correlation().toolCallId()).isNull();
                    assertThat(prepared.evidenceIds()).hasSize(1);
                    assertThat(prepared.sourceCitations()).hasSize(1);
                    SourceCitation projected = prepared.sourceCitations().getFirst();
                    assertThat(projected.sourceName()).isEqualTo(fixture.source().displayName());
                    assertThat(projected.metadata())
                            .containsEntry("provenance", AgentRuntimeCitationProjector.PROVENANCE)
                            .containsEntry("sourceId", fixture.source().sourceId().toString())
                            .containsEntry("versionId", fixture.source().versionId().toString())
                            .containsEntry("contentHash", fixture.source().contentHash())
                            .containsEntry("file_id", fixture.fileId().toString());
                })
                .verifyComplete();

        ArgumentCaptor<SourceEvidenceResolution.Request> request =
                ArgumentCaptor.forClass(SourceEvidenceResolution.Request.class);
        verify(sourceResolution).resolveForEvidence(request.capture());
        assertThat(request.getValue().explicitSourceId()).isEqualTo(fixture.source().sourceId());
        assertThat(request.getValue().explicitVersionId()).isEqualTo(fixture.source().versionId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentRuntimeAuthorizedEvidenceAppend>> batch = ArgumentCaptor.forClass(List.class);
        verify(evidenceLedger).appendAuthorizedBatch(batch.capture());
        assertThat(batch.getValue()).hasSize(1);
        AgentRuntimeEvidenceDraft draft = batch.getValue().getFirst().draft();
        assertThat(draft.runId()).isEqualTo(fixture.runId());
        assertThat(draft.toolCallId()).isEqualTo(fixture.toolCallId());
        assertThat(draft.metadata())
                .containsEntry("validatedBy", "SOURCE_REGISTRY")
                .containsEntry("retrievalPath", "DIRECT_RAG");
    }

    @Test
    void legacyNumericIndexVersionFallsBackToPinnedSourceRegistryLineage() {
        Fixture fixture = fixture();
        SourceCitation citation = new SourceCitation(
                fixture.source().displayName(),
                "Founded in 2005.",
                Map.of(
                        "doc_type", "knowledge_page",
                        "version_id", 5,
                        "source_version", 5,
                        "index_version_id", 5
                ),
                "kb::page-id:p0:c0",
                0.91f
        );
        when(idSource.next("direct-rag-run")).thenReturn(fixture.runId());
        when(idSource.next("direct-rag-tool-call")).thenReturn(fixture.toolCallId());
        when(sourceResolution.resolveForEvidence(any())).thenReturn(Mono.just(fixture.source()));
        when(evidenceLedger.appendAuthorizedBatch(any())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(List.of(record(
                    fixture,
                    batch.getFirst().draft(),
                    UUID.fromString("c77ebf4c-6ad3-4e4d-bfc1-f7da34fe59bf")
            )));
        });

        StepVerifier.create(service.prepare(fixture.accepted(), fixture.taskId(), List.of(citation)))
                .assertNext(prepared -> {
                    assertThat(prepared.evidenceIds()).hasSize(1);
                    assertThat(prepared.sourceCitations()).singleElement()
                            .satisfies(projected -> assertThat(projected.metadata())
                                    .containsEntry("sourceId", fixture.source().sourceId().toString())
                                    .containsEntry("versionId", fixture.source().versionId().toString())
                                    .containsEntry("contentHash", fixture.source().contentHash())
                                    .doesNotContainKey("version_id"));
                })
                .verifyComplete();

        ArgumentCaptor<SourceEvidenceResolution.Request> request =
                ArgumentCaptor.forClass(SourceEvidenceResolution.Request.class);
        verify(sourceResolution).resolveForEvidence(request.capture());
        assertThat(request.getValue().explicitSourceId()).isEqualTo(fixture.source().sourceId());
        assertThat(request.getValue().explicitVersionId()).isEqualTo(fixture.source().versionId());
        verify(evidenceLedger).appendAuthorizedBatch(any());
    }

    @Test
    void agentRegistryTurnIgnoresSessionMemoryCitationsWhenCommittingSelectedSources() {
        Fixture fixture = fixture();
        SourceCitation selectedSource = new SourceCitation(
                fixture.source().displayName(),
                "Founded in 2005.",
                Map.of("file_id", fixture.fileId().toString()),
                "chunk-17",
                0.91f
        );
        SourceCitation sessionMemory = new SourceCitation(
                "chat_message",
                "Compare the attached source with the prior conversation.",
                Map.of(
                        "source", "chat_message",
                        "doc_type", "agent_session_memory",
                        "sessionId", fixture.accepted().sessionId().toString()
                ),
                null,
                0.2f
        );
        when(idSource.next("direct-rag-run")).thenReturn(fixture.runId());
        when(idSource.next("direct-rag-tool-call")).thenReturn(fixture.toolCallId());
        when(sourceResolution.resolveForEvidence(any())).thenReturn(Mono.just(fixture.source()));
        when(evidenceLedger.appendAuthorizedBatch(any())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(List.of(record(
                    fixture,
                    batch.getFirst().draft(),
                    UUID.fromString("528a70c0-a4cc-4a28-a307-fd36ba31cc9a")
            )));
        });

        StepVerifier.create(service.prepare(
                        fixture.accepted(),
                        fixture.taskId(),
                        List.of(selectedSource, sessionMemory)
                ))
                .assertNext(prepared -> {
                    assertThat(prepared.evidenceIds()).hasSize(1);
                    assertThat(prepared.sourceCitations()).singleElement()
                            .satisfies(citation -> assertThat(citation.sourceName())
                                    .isEqualTo(fixture.source().displayName()));
                })
                .verifyComplete();

        verify(sourceResolution).resolveForEvidence(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentRuntimeAuthorizedEvidenceAppend>> batch =
                ArgumentCaptor.forClass(List.class);
        verify(evidenceLedger).appendAuthorizedBatch(batch.capture());
        assertThat(batch.getValue()).singleElement()
                .satisfies(append -> assertThat(append.draft().chunkId()).isEqualTo("chunk-17"));
    }

    @Test
    void spoofedLineageFailsClosedBeforeEvidenceAppend() {
        Fixture fixture = fixture();
        String spoofedHash = "f".repeat(64);
        SourceCitation citation = new SourceCitation(
                fixture.source().displayName(),
                "Founded in 2005.",
                Map.of(
                        "sourceId", fixture.source().sourceId().toString(),
                        "versionId", fixture.source().versionId().toString(),
                        "contentHash", spoofedHash
                ),
                "chunk-17",
                1.0f
        );
        when(idSource.next("direct-rag-run")).thenReturn(fixture.runId());
        when(idSource.next("direct-rag-tool-call")).thenReturn(fixture.toolCallId());
        when(sourceResolution.resolveForEvidence(any())).thenReturn(Mono.just(fixture.source()));

        StepVerifier.create(service.prepare(fixture.accepted(), fixture.taskId(), List.of(citation)))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("lineage does not match"))
                .verify();

        verify(evidenceLedger, never()).appendAuthorizedBatch(any());
    }

    @Test
    void chatAndRegistryDisabledTurnsRemainConversationOwned() {
        Fixture fixture = fixture();
        SourceCitation citation = new SourceCitation("source", "excerpt", Map.of(), "chunk", null);
        AcceptedUserTurn chat = new AcceptedUserTurn(
                fixture.accepted().sessionId(),
                fixture.accepted().userMessageId(),
                fixture.accepted().branchId(),
                fixture.accepted().turnId(),
                "question",
                AssistantInteractionMode.CHAT,
                fixture.accepted().sourceContext()
        );

        StepVerifier.create(service.prepare(chat, fixture.taskId(), List.of(citation)))
                .verifyComplete();

        AcceptedUserTurn compatibility = fixture.accepted().withSourceContext(
                AcceptedTurnSourceContext.disabled(List.of(fixture.fileId()), List.of())
        );
        StepVerifier.create(service.prepare(compatibility, fixture.taskId(), List.of(citation)))
                .verifyComplete();

        verify(sourceResolution, never()).resolveForEvidence(any());
        verify(evidenceLedger, never()).appendAuthorizedBatch(any());
    }

    @Test
    void provenanceFollowUpReauthorizesCanonicalLineageWithoutInheritingSourceBinding() {
        Fixture fixture = fixture();
        AcceptedUserTurn followUp = fixture.accepted().withSourceContext(
                AcceptedTurnSourceContext.empty(false)
        );
        SourceCitation citation = new SourceCitation(
                fixture.source().displayName(),
                "Founded in 2005.",
                Map.of(
                        "sourceId", fixture.source().sourceId().toString(),
                        "versionId", fixture.source().versionId().toString(),
                        "contentHash", fixture.source().contentHash(),
                        "retrievalPath", "PROVENANCE_FOLLOW_UP"
                ),
                "chunk-17",
                0.91f
        );
        when(idSource.next("direct-rag-run")).thenReturn(fixture.runId());
        when(idSource.next("direct-rag-tool-call")).thenReturn(fixture.toolCallId());
        when(sourceResolution.resolveForEvidence(any())).thenReturn(Mono.just(fixture.source()));
        when(evidenceLedger.appendAuthorizedBatch(any())).thenAnswer(invocation -> {
            List<AgentRuntimeAuthorizedEvidenceAppend> batch = invocation.getArgument(0);
            return Mono.just(List.of(record(
                    fixture,
                    batch.getFirst().draft(),
                    UUID.fromString("d3e3af47-acde-4c63-8fea-bc645eaa1f16")
            )));
        });

        StepVerifier.create(service.prepareFollowUp(followUp, fixture.taskId(), List.of(citation)))
                .assertNext(prepared -> {
                    assertThat(prepared.evidenceIds()).hasSize(1);
                    assertThat(prepared.sourceCitations()).singleElement()
                            .satisfies(projected -> assertThat(projected.metadata())
                                    .containsEntry("sourceId", fixture.source().sourceId().toString())
                                    .containsEntry("versionId", fixture.source().versionId().toString()));
                })
                .verifyComplete();

        ArgumentCaptor<SourceEvidenceResolution.Request> request =
                ArgumentCaptor.forClass(SourceEvidenceResolution.Request.class);
        verify(sourceResolution).resolveForEvidence(request.capture());
        assertThat(request.getValue().explicitSourceId()).isEqualTo(fixture.source().sourceId());
        assertThat(request.getValue().explicitVersionId()).isEqualTo(fixture.source().versionId());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentRuntimeAuthorizedEvidenceAppend>> batch = ArgumentCaptor.forClass(List.class);
        verify(evidenceLedger).appendAuthorizedBatch(batch.capture());
        assertThat(batch.getValue().getFirst().draft().metadata())
                .containsEntry("retrievalPath", "PROVENANCE_FOLLOW_UP")
                .containsEntry("validatedBy", "SOURCE_REGISTRY");
    }

    private Fixture fixture() {
        UUID sessionId = UUID.fromString("10e1c7c6-e6fc-477a-99ae-ae0b73c35bf4");
        UUID branchId = UUID.fromString("81efc621-25f2-4ec8-88c4-af634e81fc5c");
        UUID turnId = UUID.fromString("41551229-475f-4909-a430-157cd55bf4ec");
        UUID taskId = UUID.fromString("3e8ac20c-74a9-4e9d-97ba-ec120b346580");
        UUID fileId = UUID.fromString("6bd2a167-ec29-4184-9536-4275484bdd72");
        SourceHandle source = new SourceHandle(
                UUID.fromString("fc97845b-3f1a-4b94-8977-41a8f436cd34"),
                UUID.fromString("7c295982-fd55-4d8f-88b8-b6a3882f8d10"),
                "source_text_1.txt",
                List.of("fixture-a"),
                "a".repeat(64),
                "text/plain",
                128,
                SourceLifecycleStatus.READY,
                null,
                null,
                Instant.parse("2026-07-20T09:00:00Z"),
                Instant.parse("2026-07-20T09:01:00Z")
        );
        AcceptedTurnSourceContext context = new AcceptedTurnSourceContext(
                List.of(fileId),
                List.of(),
                List.of(source),
                true
        );
        AcceptedUserTurn accepted = new AcceptedUserTurn(
                sessionId,
                turnId,
                branchId,
                turnId,
                "question",
                AssistantInteractionMode.AGENT,
                context
        );
        return new Fixture(
                accepted,
                taskId,
                fileId,
                source,
                UUID.fromString("31149c14-4fcb-459c-9b93-73e124d4b5e6"),
                UUID.fromString("73bb8394-64be-417b-a9d2-4e455d6cce19")
        );
    }

    private AgentRuntimeEvidenceRecord record(
            Fixture fixture,
            AgentRuntimeEvidenceDraft draft,
            UUID evidenceId
    ) {
        return new AgentRuntimeEvidenceRecord(
                evidenceId,
                draft.runId(),
                draft.sessionId(),
                draft.branchId(),
                draft.turnId(),
                draft.toolCallId(),
                draft.iteration(),
                fixture.source().sourceId(),
                fixture.source().versionId(),
                draft.chunkId(),
                fixture.source().contentHash(),
                draft.excerpt(),
                "b".repeat(64),
                draft.retrievalMethod(),
                draft.score(),
                draft.metadata(),
                Instant.parse("2026-07-20T09:02:00Z"),
                GroundingAssessment.notAssessed()
        );
    }

    private record Fixture(
            AcceptedUserTurn accepted,
            UUID taskId,
            UUID fileId,
            SourceHandle source,
            UUID runId,
            UUID toolCallId
    ) {
    }
}
