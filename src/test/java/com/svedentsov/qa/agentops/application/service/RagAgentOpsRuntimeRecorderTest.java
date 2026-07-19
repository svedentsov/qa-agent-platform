package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceArtifact;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsEvidenceLink;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceArtifactRepository;
import com.svedentsov.qa.agentops.domain.lineage.repository.AgentOpsEvidenceLinkRepository;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagAgentOpsRuntimeRecorderTest {

    @Mock
    private RunInspectorRuntimePersistenceService runtimePersistenceService;

    @Mock
    private AgentOpsEvidenceArtifactRepository evidenceArtifactRepository;

    @Mock
    private AgentOpsEvidenceLinkRepository evidenceLinkRepository;

    private RagAgentOpsRuntimeRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new RagAgentOpsRuntimeRecorder(
                runtimePersistenceService,
                evidenceArtifactRepository,
                evidenceLinkRepository,
                new AgentOpsJsonService(new ObjectMapper().findAndRegisterModules()),
                new ClaimGroundingEvaluationService()
        );
    }

    @Test
    void shouldRecordRetrievalRerankingAndGenerationTraceEvents() {
        UUID runId = UUID.randomUUID();
        OffsetDateTime startedAt = OffsetDateTime.parse("2026-05-22T10:00:00Z");
        RagAnswer answer = new RagAnswer(
                "Ответ по ипотеке заземлён в процитированной политике.",
                List.of(),
                List.of(),
                "финальный промпт",
                null,
                null,
                128,
                987L,
                "gpt-test"
        );

        when(runtimePersistenceService.recordRuntime(any(), any())).thenReturn(Mono.empty());
        when(evidenceArtifactRepository.save(any(AgentOpsEvidenceArtifact.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(evidenceLinkRepository.save(any(AgentOpsEvidenceLink.class)))
                .thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(recorder.recordCompletedRun(RagAgentOpsRuntimeRecorder.RagRuntimeCommand.builder()
                        .runId(runId)
                        .agentName("financial-assistant")
                        .modelName("fallback-model")
                        .query("Какие комиссии применяются при досрочном погашении ипотечного кредита?")
                        .answer(answer)
                        .retrievedDocuments(List.of(
                                new Document("найденный контекст 1", Map.of("source", "policy-1")),
                                new Document("найденный контекст 2", Map.of("source", "policy-2"))
                        ))
                        .rerankedDocuments(List.of(new Document("реранжированный контекст", Map.of("source", "policy-1"))))
                        .finalPrompt("финальный промпт")
                        .startedAt(startedAt)
                        .completedAt(startedAt.plusNanos(987_000_000))
                        .durationMs(987L)
                        .build()))
                .verifyComplete();

        ArgumentCaptor<List<RunInspectorRuntimePersistenceService.TraceEventCommand>> traceCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<RunInspectorRuntimePersistenceService.SignalValueCommand>> signalCaptor = ArgumentCaptor.forClass(List.class);
        verify(runtimePersistenceService).recordRuntime(signalCaptor.capture(), traceCaptor.capture());

        List<RunInspectorRuntimePersistenceService.TraceEventCommand> traces = traceCaptor.getValue();
        assertEquals(List.of("rag_retrieval", "rag_reranking", "rag_generation"),
                traces.stream().map(RunInspectorRuntimePersistenceService.TraceEventCommand::eventType).toList());
        assertEquals(List.of(0L, 1L, 2L),
                traces.stream().map(RunInspectorRuntimePersistenceService.TraceEventCommand::offsetMs).toList());
        assertEquals(2, traces.get(0).payload().get("retrievedDocumentCount"));
        assertEquals(1, traces.get(1).payload().get("rerankedDocumentCount"));
        assertEquals(128, traces.get(2).outputTokens());

        List<String> signalCodes = signalCaptor.getValue().stream()
                .map(RunInspectorRuntimePersistenceService.SignalValueCommand::signalCode)
                .toList();
        assertTrue(signalCodes.contains("retrieved_document_count"));
        assertTrue(signalCodes.contains("reranked_document_count"));
        assertTrue(signalCodes.contains("answer_latency_ms"));
    }

    @Test
    void shouldPropagateRuntimePersistenceFailure() {
        UUID runId = UUID.randomUUID();
        IllegalStateException failure = new IllegalStateException("runtime persistence failed");
        RagAnswer answer = new RagAnswer(
                "A grounded answer that is long enough to be evaluated as a claim.",
                List.of(),
                List.of(),
                "prompt",
                null,
                null,
                32,
                100L,
                "test-model"
        );
        when(runtimePersistenceService.recordRuntime(any(), any())).thenReturn(Mono.error(failure));

        StepVerifier.create(recorder.recordCompletedRun(RagAgentOpsRuntimeRecorder.RagRuntimeCommand.builder()
                        .runId(runId)
                        .agentName("rag")
                        .query("query")
                        .answer(answer)
                        .retrievedDocuments(List.of())
                        .rerankedDocuments(List.of())
                        .build()))
                .expectErrorSatisfies(error -> assertSame(failure, error))
                .verify();
    }
}
