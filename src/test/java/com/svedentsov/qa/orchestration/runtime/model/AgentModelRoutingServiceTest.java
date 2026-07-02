package com.svedentsov.qa.orchestration.runtime.model;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentModelRoutingServiceTest {

    @Test
    void routesPlannerWithConfiguredCapabilityAndExplicitModelReason() {
        LlmRouterService llmRouterService = mock(LlmRouterService.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimePlannerCapability(ModelCapability.FAST_RELIABLE);
        AgentModelRoutingService service = new AgentModelRoutingService(llmRouterService, properties);
        when(llmRouterService.getModelFor(ModelCapability.FAST_RELIABLE, "planner-model"))
                .thenReturn(Mono.just("planner-model"));

        StepVerifier.create(service.route(new AgentModelRouteRequest(
                        AgentModelRoutePurpose.PLANNER,
                        null,
                        "runtime-planner",
                        null,
                        "planner-model",
                        2000,
                        false
                )))
                .assertNext(decision -> {
                    assertThat(decision.capability()).isEqualTo(ModelCapability.FAST_RELIABLE);
                    assertThat(decision.modelName()).isEqualTo("planner-model");
                    assertThat(decision.routeReason()).isEqualTo("explicit_model_override");
                    assertThat(decision.fallbackReason()).isNull();
                })
                .verifyComplete();
    }
}
