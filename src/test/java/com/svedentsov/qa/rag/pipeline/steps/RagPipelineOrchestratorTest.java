package com.svedentsov.qa.rag.pipeline.steps;

import com.svedentsov.qa.agentops.application.service.RagAgentOpsRuntimeRecorder;
import com.svedentsov.qa.assistant.contract.AssistantTaskEventPort;
import com.svedentsov.qa.monitoring.AuditLoggingService.AuditLoggingService;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.pipeline.RagFlowContext;
import com.svedentsov.qa.rag.postprocessing.RagPostProcessingOrchestrator;
import com.svedentsov.qa.shared.metrics.MetricService;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RagPipelineOrchestratorTest {

    @Mock
    private GenerationStep generationStep;

    @Mock
    private RagPostProcessingOrchestrator postProcessingOrchestrator;

    @Mock
    private AuditLoggingService auditLoggingService;

    @Mock
    private TaskLifecycleService taskLifecycleService;

    @Mock
    private AssistantTaskEventPort taskEventPort;

    @Mock
    private MetricService metricService;

    @Mock
    private RagResponseProcessor responseProcessor;

    @Mock
    private RagAgentOpsRuntimeRecorder agentOpsRuntimeRecorder;

    @Test
    void queryDoesNotReportSuccessWhenTerminalAuditFails() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        IllegalStateException auditFailure = new IllegalStateException("audit failed");
        RagAnswer generatedAnswer = new RagAnswer(
                "answer",
                List.of(),
                List.of(),
                "prompt",
                null,
                null,
                10,
                25L,
                "test-model"
        );
        when(generationStep.process(any(RagFlowContext.class)))
                .thenAnswer(invocation -> Mono.just(
                        invocation.<RagFlowContext>getArgument(0).withFinalAnswer(generatedAnswer)));
        when(responseProcessor.extractFinalAnswer("answer")).thenReturn("answer");
        when(responseProcessor.stabilizeFinalAnswerFromDocuments(eq("answer"), anyList(), eq("query")))
                .thenReturn("answer");
        when(auditLoggingService.logInteraction(
                any(), any(), any(), any(), any(), anyList(), any(), any(), anyList()
        )).thenReturn(Mono.error(auditFailure));
        when(agentOpsRuntimeRecorder.recordCompletedRun(any())).thenReturn(Mono.empty());
        RagPipelineOrchestrator orchestrator = orchestrator();

        StepVerifier.create(orchestrator.queryAsync(
                        UUID.randomUUID(),
                        "query",
                        List.of(),
                        5,
                        0.7,
                        sessionId,
                        taskId,
                        List.of(),
                        List.of(),
                        "test-model"
                ))
                .expectErrorSatisfies(error ->
                        assertThat(Exceptions.unwrapMultiple(error)).contains(auditFailure))
                .verify();

        verify(agentOpsRuntimeRecorder).recordCompletedRun(any());
    }

    @Test
    void streamEmitsGeneratedPartsButDoesNotHideTerminalAuditFailure() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        IllegalStateException auditFailure = new IllegalStateException("audit failed");
        StreamingResponsePart.Content content = new StreamingResponsePart.Content("answer");
        when(generationStep.generateStructuredStream(any(), anyList(), anyList(), eq("test-model")))
                .thenReturn(Flux.just(content));
        when(responseProcessor.extractFinalAnswer("answer")).thenReturn("answer");
        when(responseProcessor.stabilizeFinalAnswerFromSources(eq("answer"), anyList(), eq("query")))
                .thenReturn("answer");
        when(auditLoggingService.logInteraction(
                any(), any(), any(), any(), any(), anyList(), any(), any(), anyList()
        )).thenReturn(Mono.error(auditFailure));
        when(agentOpsRuntimeRecorder.recordCompletedRun(any())).thenReturn(Mono.empty());

        StepVerifier.create(orchestrator().queryStream(
                        UUID.randomUUID(),
                        "query",
                        List.of(),
                        5,
                        0.7,
                        sessionId,
                        taskId,
                        List.of(),
                        List.of(),
                        "test-model"
                ))
                .expectNext(content)
                .expectErrorSatisfies(error ->
                        assertThat(Exceptions.unwrapMultiple(error)).contains(auditFailure))
                .verify();

        verify(agentOpsRuntimeRecorder).recordCompletedRun(any());
    }

    @Test
    void streamDoesNotTurnAuxiliaryAgentOpsFailureIntoAssistantError() {
        UUID sessionId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        StreamingResponsePart.Content content = new StreamingResponsePart.Content("answer");
        when(generationStep.generateStructuredStream(any(), anyList(), anyList(), eq("test-model")))
                .thenReturn(Flux.just(content));
        when(responseProcessor.extractFinalAnswer("answer")).thenReturn("answer");
        when(responseProcessor.stabilizeFinalAnswerFromSources(eq("answer"), anyList(), eq("query")))
                .thenReturn("answer");
        when(auditLoggingService.logInteraction(
                any(), any(), any(), any(), any(), anyList(), any(), any(), anyList()
        )).thenReturn(Mono.empty());
        when(agentOpsRuntimeRecorder.recordCompletedRun(any()))
                .thenReturn(Mono.error(new IllegalStateException("analytics storage unavailable")));

        StepVerifier.create(orchestrator().queryStream(
                        UUID.randomUUID(), "query", List.of(), 5, 0.7, sessionId, taskId,
                        List.of(), List.of(), "test-model"))
                .expectNext(content)
                .verifyComplete();

        verify(agentOpsRuntimeRecorder).recordCompletedRun(any());
    }

    private RagPipelineOrchestrator orchestrator() {
        return new RagPipelineOrchestrator(
                List.of(generationStep),
                postProcessingOrchestrator,
                auditLoggingService,
                taskLifecycleService,
                taskEventPort,
                metricService,
                responseProcessor,
                agentOpsRuntimeRecorder,
                false
        );
    }
}
