package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
class AgentRuntimeWorkflowInvokerTest {

    @Mock
    private AgentRuntimeService runtimeService;

    @Test
    void invokeRunsRuntimeLoopInAgentModeAndMapsResult() {
        UUID sessionId = UUID.randomUUID();
        UUID executionId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        AgentRuntimeResult runtimeResult = new AgentRuntimeResult(
                "runtime answer",
                false,
                List.of(new AgentRuntimeObservation(
                        "tms-chat",
                        AgentRuntimeObservation.Status.SUCCESS,
                        "found tests",
                        Map.of("testNames", List.of("Checkout smoke"))
                )),
                List.of(Map.of("event", AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED))
        );
        when(runtimeService.run(any(UniversalRequest.class), any(AgentContext.class), eq(executionId)))
                .thenReturn(Mono.just(runtimeResult));

        AgentRuntimeWorkflowInvoker invoker = new AgentRuntimeWorkflowInvoker(runtimeService);
        AgentContext context = new AgentContext(sessionId, "trace-1", Map.of(
                "mode", InteractionMode.CHAT.name(),
                "fileIds", List.of(fileId.toString()),
                "modelName", "runtime-model"
        ));

        StepVerifier.create(invoker.invoke("Find checkout tests", context, executionId))
                .assertNext(results -> {
                    assertThat(results).hasSize(1);
                    AgentResult result = results.getFirst();
                    assertThat(result.agentName()).isEqualTo(AgentRuntimeWorkflowInvoker.RUNTIME_AGENT);
                    assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCESS);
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
        assertThat(contextCaptor.getValue().payload()).containsEntry("mode", InteractionMode.AGENT.name());
    }
}
