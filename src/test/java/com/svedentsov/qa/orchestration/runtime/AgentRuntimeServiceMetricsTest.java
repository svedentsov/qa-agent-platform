package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.loop.AgentRuntimeLoopPort;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeServiceMetricsTest {

    @Mock
    private AgentCapabilityCatalogService catalogService;

    @Mock
    private AgentRuntimeLoopPort conversationLoop;

    @Mock
    private AgentRuntimeTurnMetrics metrics;

    @Test
    void recordsSynchronousSetupFailureAsFailedExplicitTurn() {
        AgentRuntimeService service = new AgentRuntimeService(
                catalogService,
                conversationLoop,
                new AgentWorkflowProperties(),
                metrics,
                OrchestrationTelemetry.noop()
        );
        UUID fileId = UUID.randomUUID();
        UniversalRequest request = new UniversalRequest(
                "read selected file",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(fileId),
                List.of(),
                List.of(),
                List.of(),
                null,
                InteractionMode.AGENT
        );
        when(catalogService.build(any(AgentCapabilityCatalogRequest.class)))
                .thenThrow(new IllegalStateException("catalog unavailable"));

        StepVerifier.create(service.run(request, new AgentContext(Map.of()), UUID.randomUUID()))
                .expectErrorMessage("catalog unavailable")
                .verify();

        verify(metrics).record(
                org.mockito.ArgumentMatchers.eq(AgentRuntimeStatus.FAILED),
                org.mockito.ArgumentMatchers.eq(true),
                anyLong()
        );
    }
}
