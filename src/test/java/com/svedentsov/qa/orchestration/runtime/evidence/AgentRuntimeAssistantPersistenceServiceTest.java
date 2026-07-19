package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.chat.domain.model.MessageRole;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeAssistantPersistenceServiceTest {

    @Test
    void savesAssistantAndLinksOnlyOrderedManifestEvidence() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentRuntimeEvidenceLedgerService ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        AgentRuntimeAssistantPersistenceService service = new AgentRuntimeAssistantPersistenceService(
                messages,
                ledger
        );
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord evidence = evidence(correlation, evidenceId);
        ChatMessage assistant = assistant(correlation);
        assistant.setId(UUID.randomUUID());
        AgentRuntimeCitation citation = new AgentRuntimeCitation(
                UUID.randomUUID(), assistant.getId(), 0, evidenceId, evidence.sourceId(), evidence.versionId(),
                evidence.chunkId(), evidence.contentHash(), evidence.excerpt(), "guide.txt", evidence.score()
        );
        when(ledger.evidenceForSelection(correlation, List.of(evidenceId)))
                .thenReturn(Mono.just(List.of(evidence)));
        when(messages.save(assistant)).thenReturn(Mono.just(assistant));
        when(ledger.linkCitations(assistant.getId(), List.of(evidence)))
                .thenReturn(Mono.just(List.of(citation)));

        StepVerifier.create(service.save(assistant, correlation, List.of(evidenceId)))
                .assertNext(saved -> {
                    assertThat(saved.assistantMessageId()).isEqualTo(assistant.getId());
                    assertThat(saved.citations()).containsExactly(citation);
                    assertThat(saved.sourceCitations()).singleElement().satisfies(projected ->
                            assertThat(projected.metadata())
                                    .containsEntry("evidenceId", evidenceId.toString())
                                    .containsEntry("provenance", "EVIDENCE_LEDGER")
                    );
                })
                .verifyComplete();
    }

    @Test
    void rejectsMissingOrWrongCoordinateManifestBeforeAssistantInsert() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentRuntimeEvidenceLedgerService ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        AgentRuntimeAssistantPersistenceService service = new AgentRuntimeAssistantPersistenceService(
                messages,
                ledger
        );
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID foreignEvidenceId = UUID.randomUUID();
        when(ledger.evidenceForSelection(correlation, List.of(foreignEvidenceId)))
                .thenReturn(Mono.just(List.of()));

        StepVerifier.create(service.save(
                        assistant(correlation),
                        correlation,
                        List.of(foreignEvidenceId)
                ))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("wrong runtime coordinates"))
                .verify();

        verify(messages, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void commitOrOutboxFailureIsReturnedInsteadOfPublishingAssistantResult() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentRuntimeEvidenceLedgerService ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        AgentRuntimeTurnCommitRepository commits = mock(AgentRuntimeTurnCommitRepository.class);
        AgentRuntimeAssistantPersistenceService service = new AgentRuntimeAssistantPersistenceService(
                messages, ledger, commits);
        AgentRuntimeCorrelationIds correlation = correlation();
        UUID evidenceId = UUID.randomUUID();
        AgentRuntimeEvidenceRecord evidence = evidence(correlation, evidenceId);
        ChatMessage assistant = assistant(correlation);
        assistant.setId(UUID.randomUUID());
        when(ledger.evidenceForSelection(correlation, List.of(evidenceId)))
                .thenReturn(Mono.just(List.of(evidence)));
        when(messages.save(assistant)).thenReturn(Mono.just(assistant));
        when(ledger.linkCitations(assistant.getId(), List.of(evidence))).thenReturn(Mono.just(List.of()));
        when(commits.commit(assistant, correlation, List.of(evidenceId)))
                .thenReturn(Mono.error(new IllegalStateException("outbox unavailable")));

        StepVerifier.create(service.save(assistant, correlation, List.of(evidenceId)))
                .expectErrorMatches(error -> error instanceof IllegalStateException
                        && error.getMessage().contains("outbox unavailable"))
                .verify();

        verify(commits).commit(assistant, correlation, List.of(evidenceId));
    }

    @Test
    void terminalOutcomeWithoutEvidenceStillCommitsMessageAndOutbox() {
        ChatMessageRepository messages = mock(ChatMessageRepository.class);
        AgentRuntimeEvidenceLedgerService ledger = mock(AgentRuntimeEvidenceLedgerService.class);
        AgentRuntimeTurnCommitRepository commits = mock(AgentRuntimeTurnCommitRepository.class);
        AgentRuntimeAssistantPersistenceService service = new AgentRuntimeAssistantPersistenceService(
                messages, ledger, commits);
        AgentRuntimeCorrelationIds correlation = correlation();
        ChatMessage assistant = assistant(correlation);
        assistant.setId(UUID.randomUUID());
        when(ledger.evidenceForSelection(correlation, List.of())).thenReturn(Mono.just(List.of()));
        when(messages.save(assistant)).thenReturn(Mono.just(assistant));
        when(ledger.linkCitations(assistant.getId(), List.of())).thenReturn(Mono.just(List.of()));
        when(commits.commit(assistant, correlation, List.of()))
                .thenReturn(Mono.just(mock(AgentRuntimeTurnCommit.class)));

        StepVerifier.create(service.save(assistant, correlation, List.of()))
                .assertNext(saved -> assertThat(saved.assistantMessageId()).isEqualTo(assistant.getId()))
                .verifyComplete();

        verify(commits).commit(assistant, correlation, List.of());
    }

    @Test
    void evidenceManifestHashIsOrderedAndDeterministic() {
        UUID first = UUID.fromString("00000000-0000-4000-8000-000000000001");
        UUID second = UUID.fromString("00000000-0000-4000-8000-000000000002");
        assertThat(AgentRuntimeTurnCommitRepository.manifestHash(List.of(first, second)))
                .hasSize(64)
                .isEqualTo(AgentRuntimeTurnCommitRepository.manifestHash(List.of(first, second)))
                .isNotEqualTo(AgentRuntimeTurnCommitRepository.manifestHash(List.of(second, first)));
    }

    private static ChatMessage assistant(AgentRuntimeCorrelationIds correlation) {
        return ChatMessage.builder()
                .sessionId(correlation.sessionId())
                .parentId(correlation.turnId())
                .branchId(correlation.branchId())
                .turnId(correlation.turnId())
                .taskId(correlation.taskId())
                .role(MessageRole.ASSISTANT)
                .content("grounded answer")
                .build();
    }

    private static AgentRuntimeEvidenceRecord evidence(
            AgentRuntimeCorrelationIds correlation,
            UUID evidenceId
    ) {
        Instant recordedAt = Instant.now();
        return new AgentRuntimeEvidenceRecord(
                evidenceId, correlation.runId(), correlation.sessionId(), correlation.branchId(),
                correlation.turnId(), UUID.randomUUID(), 0, UUID.randomUUID(), UUID.randomUUID(),
                "chunk", "a".repeat(64), "verified excerpt", "b".repeat(64),
                EvidenceRetrievalMethod.FTS, 0.9d, Map.of(), recordedAt,
                GroundingAssessment.legacyUnknown(recordedAt)
        );
    }

    private static AgentRuntimeCorrelationIds correlation() {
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
}
