package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeDiagnosticsServiceTest {

    @Test
    void buildsDiagnosticsFromFlagsIdentityAndScopedCatalog() {
        AgentCapabilityCatalogService catalogService = mock(AgentCapabilityCatalogService.class);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeLoopEnabled(true);
        properties.setRouteAgentModeFirst(true);
        properties.setRuntimeMaxIterations(7);
        properties.setRuntimeMaxEstimatedTokens(12345);
        properties.setRuntimeCostProvider("test-provider");
        properties.setRuntimeCostCurrency("EUR");
        properties.setRuntimeInputCostPer1kTokens(1.25);
        properties.setRuntimeOutputCostPer1kTokens(4.50);
        properties.setRuntimeMaxEstimatedCost(2.0);
        properties.getRuntimeModelPricing().put("qa-model", new AgentWorkflowProperties.RuntimeModelPricing());
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(3, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of());
        RequestIdentity identity = new RequestIdentity(
                "qa@example.test",
                "user-1",
                List.of("ROLE_QA"),
                List.of("AGENT_RUNTIME_READ"),
                List.of("project-a"),
                List.of("tenant-a")
        );

        when(catalogService.build(any(AgentCapabilityCatalogRequest.class))).thenReturn(catalog);

        UUID sessionId = UUID.randomUUID();
        AgentSessionLifecycleService lifecycleService = new AgentSessionLifecycleService(null);
        lifecycleService.markRunning(sessionId, UUID.randomUUID());
        AgentRuntimeDiagnosticsService service = new AgentRuntimeDiagnosticsService(
                catalogService,
                properties,
                new AgentProjectInstructionBoundaryService(),
                lifecycleService
        );

        StepVerifier.create(service.diagnostics(CapabilityProfile.AGENT, sessionId)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .assertNext(response -> {
                    assertThat(response.flags().runtimeLoopEnabled()).isTrue();
                    assertThat(response.flags().routeAgentModeFirst()).isTrue();
                    assertThat(response.limits().runtimeMaxIterations()).isEqualTo(7);
                    assertThat(response.limits().runtimeMaxEstimatedTokens()).isEqualTo(12345);
                    assertThat(response.limits().runtimeCostProvider()).isEqualTo("test-provider");
                    assertThat(response.limits().runtimeCostCurrency()).isEqualTo("EUR");
                    assertThat(response.limits().runtimeInputCostPer1kTokens()).isEqualTo(1.25);
                    assertThat(response.limits().runtimeOutputCostPer1kTokens()).isEqualTo(4.50);
                    assertThat(response.limits().runtimeMaxEstimatedCost()).isEqualTo(2.0);
                    assertThat(response.limits().runtimeModelPricingCount()).isEqualTo(1);
                    assertThat(response.isolation().sessionId()).isEqualTo(sessionId);
                    assertThat(response.isolation().username()).isEqualTo("qa@example.test");
                    assertThat(response.isolation().projectId()).isEqualTo("project-a");
                    assertThat(response.catalog()).isSameAs(catalog);
                    assertThat(response.stability()).isNotNull();
                    assertThat(response.stability().projectInstructionBoundaryEnabled()).isTrue();
                    assertThat(response.stability().sessionLifecycleEnabled()).isTrue();
                    assertThat(response.stability().ordinaryTurnQueuePolicy()).isEqualTo("FIFO_WITH_CONTROL_BYPASS_BASE");
                    assertThat(response.stability().projectInstructionBoundary()).containsKeys(
                            "trustedRoot",
                            "gitRootFound",
                            "acceptedCount",
                            "rejectedCount",
                            "hasBlockedInstructions"
                    );
                    assertThat(response.stability().sessionLifecycle())
                            .containsEntry("sessionId", sessionId.toString())
                            .containsEntry("status", "RUNNING");
                })
                .verifyComplete();
    }
}
