package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowCommand;
import com.svedentsov.qa.assistant.contract.AssistantWorkflowResult;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.adapter.JdkFlowAdapter;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeWorkflowAdapterTest {

    @Mock
    private AgentRuntimeService runtimeService;

    @Test
    void neutralPortPreservesContextAndResultSemantics() {
        UUID sessionId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "neutral result",
                false,
                List.of(),
                List.of(),
                null,
                java.util.List.of()
        );
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(executionId)))
                .thenReturn(Mono.just(runtimeResult));

        AgentRuntimeWorkflowAdapter adapter = new AgentRuntimeWorkflowAdapter(runtimeService);
        AssistantWorkflowCommand command = new AssistantWorkflowCommand(
                "Inspect regression risk",
                sessionId,
                "trace-neutral",
                Map.of("modelName", "qa-model"),
                executionId
        );

        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(adapter.invoke(command)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AssistantWorkflowResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("neutral result");
                    assertThat(result.details()).containsEntry("executionId", executionId.toString());
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> context = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(any(UniversalRequest.class), context.capture(), eq(executionId));
        assertThat(context.getValue().sessionId()).isEqualTo(sessionId);
        assertThat(context.getValue().traceId()).isEqualTo("trace-neutral");
    }

    @Test
    void invokeRunsRuntimeLoopInAgentModeAndMapsResult() {
        UUID sessionId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        UUID clientTurnId = UUID.randomUUID();
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "runtime answer",
                false,
                List.of(new AgentRuntimeObservation(
                        "tms-chat",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "found tests",
                        Map.of("testNames", List.of("Checkout smoke"))
                )),
                List.of(Map.of("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED)),
                null,
                java.util.List.of()
        );
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(executionId)))
                .thenReturn(Mono.just(runtimeResult));

        AgentRuntimeWorkflowAdapter adapter = new AgentRuntimeWorkflowAdapter(runtimeService);
        AgentContext context = new AgentContext(sessionId, "trace-1", Map.of(
                "mode", InteractionMode.CHAT.name(),
                "fileIds", List.of(fileId.toString()),
                "modelName", "runtime-model",
                "clientTurnId", clientTurnId.toString()
        ));

        AssistantWorkflowCommand command = new AssistantWorkflowCommand(
                "Find checkout tests", context.sessionId(), context.traceId(), context.payload(), executionId);
        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(adapter.invoke(command)))
                .assertNext(result -> {
                    assertThat(result.assistantName()).isEqualTo(AgentRuntimeWorkflowAdapter.RUNTIME_AGENT);
                    assertThat(result.status()).isEqualTo(AssistantWorkflowResult.Status.SUCCESS);
                    assertThat(result.summary()).isEqualTo("runtime answer");
                    assertThat(result.details())
                            .containsEntry("runtime", true)
                            .containsEntry("executionId", executionId.toString())
                            .containsEntry("finalAnswer", "runtime answer");
                    assertThat((List<?>) result.details().get("observations")).hasSize(1);
                    assertThat((List<?>) result.details().get("trace")).hasSize(1);
                })
                .verifyComplete();

        ArgumentCaptor<UniversalRequest> requestCaptor = ArgumentCaptor.forClass(UniversalRequest.class);
        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(runtimeService).run(requestCaptor.capture(), contextCaptor.capture(), eq(executionId));

        UniversalRequest request = requestCaptor.getValue();
        assertThat(request.query()).isEqualTo("Find checkout tests");
        assertThat(request.mode()).isEqualTo(InteractionMode.AGENT);
        assertThat(request.sessionId()).isEqualTo(sessionId);
        assertThat(request.fileIds()).containsExactly(fileId);
        assertThat(request.modelName()).isEqualTo("runtime-model");
        assertThat(request.clientTurnId()).isEqualTo(clientTurnId);
        assertThat(contextCaptor.getValue().payload()).containsEntry("mode", InteractionMode.AGENT.name());
    }

    @Test
    void nonEmptyTimeoutAnswerRemainsFailure() {
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "Partial text returned before timeout",
                true,
                List.of(),
                List.of(),
                AgentRuntimeStatus.TIMEOUT,
                java.util.List.of()
        );
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(null)))
                .thenReturn(Mono.just(runtimeResult));

        AgentRuntimeWorkflowAdapter adapter = new AgentRuntimeWorkflowAdapter(runtimeService);

        AssistantWorkflowCommand command = new AssistantWorkflowCommand(
                "run", null, null, Map.of(), null);
        StepVerifier.create(JdkFlowAdapter.flowPublisherToFlux(adapter.invoke(command)))
                .assertNext(result -> {
                    assertThat(result.status()).isEqualTo(AssistantWorkflowResult.Status.FAILURE);
                    assertThat(result.summary()).isEqualTo("Partial text returned before timeout");
                    assertThat(result.details())
                            .containsEntry("runtimeStatus", "TIMEOUT")
                            .containsEntry("turnOutcome", "TIMED_OUT")
                            .containsEntry("runtimeSuccessful", false);
                })
                .verifyComplete();
    }
}
