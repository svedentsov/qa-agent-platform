package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeAuthorizationOrderingTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private CustomAgentRuntimeService customAgentRuntimeService;

    @Test
    void unauthorizedControlledAgentIsRejectedBeforeApprovalOrSideEffect() {
        AtomicInteger approvalCreations = new AtomicInteger();
        AgentRuntimeAgentCallExecutor executor = executor(
                approvalCreations,
                (agentName, context, capability, approvalSatisfied) -> Optional.of("missing DATABASE:SAMPLE scope")
        );

        StepVerifier.create(executor.execute(
                        decision(),
                        state(controlledAgent()),
                        UUID.randomUUID()
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("DATABASE:SAMPLE");
                    assertThat(observation.details())
                            .containsEntry("failureCode", "AGENT_AUTHORIZATION_DENIED")
                            .containsEntry("authorizationCheckedBeforeApproval", true)
                            .containsEntry("target", "data-subset-masker");
                })
                .verifyComplete();

        assertThat(approvalCreations).hasValue(0);
        verify(orchestratorService, never()).runSingleAgent(any(), any());
        verify(orchestratorService, never()).runSingleAgentApproved(any(), any(), any());
    }

    @Test
    void authorizedControlledAgentCreatesOneApprovalAndResumeDoesNotCreateAnother() {
        AtomicInteger approvalCreations = new AtomicInteger();
        AtomicInteger authorizationChecks = new AtomicInteger();
        AgentRuntimeAgentCallExecutor executor = executor(
                approvalCreations,
                (agentName, context, capability, approvalSatisfied) -> {
                    authorizationChecks.incrementAndGet();
                    return Optional.empty();
                }
        );
        AgentRuntimeState state = state(controlledAgent());
        UUID taskId = UUID.randomUUID();

        StepVerifier.create(executor.execute(decision(), state, taskId))
                .assertNext(observation ->
                        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.PENDING_APPROVAL))
                .verifyComplete();

        assertThat(approvalCreations).hasValue(1);
        verify(orchestratorService, never()).runSingleAgent(any(), any());
        verify(orchestratorService, never()).runSingleAgentApproved(any(), any(), any());

        when(orchestratorService.runSingleAgentApproved(
                eq("data-subset-masker"),
                any(AgentContext.class),
                eq("approval-1")
        )).thenReturn(Mono.just(new AgentResult(
                "data-subset-masker",
                AgentResult.Status.SUCCESS,
                "Masking completed",
                Map.of("answer", "Masking completed")
        )));

        StepVerifier.create(executor.execute(decision(), state, taskId, true, "approval-1"))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("Masking completed");
                })
                .verifyComplete();

        assertThat(approvalCreations).hasValue(1);
        assertThat(authorizationChecks).hasValue(2);
        verify(orchestratorService).runSingleAgentApproved(
                eq("data-subset-masker"),
                any(AgentContext.class),
                eq("approval-1")
        );
        verify(orchestratorService, never()).runSingleAgent(any(), any());
    }

    @Test
    void approvedExecutionRevalidatesTheExactCheckpointBeforeSideEffect() {
        AtomicInteger approvalCreations = new AtomicInteger();
        AtomicInteger approvedCheckpointChecks = new AtomicInteger();
        AgentCapability checkpoint = controlledAgent();
        AgentRuntimeAgentCallExecutor executor = executor(
                approvalCreations,
                (agentName, context, checkedCapability, approvalSatisfied) -> {
                    if (approvalSatisfied) {
                        approvedCheckpointChecks.incrementAndGet();
                        assertThat(checkedCapability).isSameAs(checkpoint);
                        return Optional.of("checkpoint changed after approval");
                    }
                    return Optional.empty();
                }
        );

        StepVerifier.create(executor.execute(
                        decision(),
                        state(checkpoint),
                        UUID.randomUUID(),
                        true,
                        "approval-1"
                ))
                .assertNext(observation -> {
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
                    assertThat(observation.summary()).contains("checkpoint changed");
                })
                .verifyComplete();

        assertThat(approvedCheckpointChecks).hasValue(1);
        assertThat(approvalCreations).hasValue(0);
        verify(orchestratorService, never()).runSingleAgent(any(), any());
        verify(orchestratorService, never()).runSingleAgentApproved(any(), any(), any());
    }

    private AgentRuntimeAgentCallExecutor executor(
            AtomicInteger approvalCreations,
            AgentRuntimeAgentCallExecutor.AuthorizationHandler authorizationHandler
    ) {
        return new AgentRuntimeAgentCallExecutor(
                orchestratorService,
                customAgentRuntimeService,
                (capability, decision, state, taskId) -> {
                    approvalCreations.incrementAndGet();
                    return Mono.just(new AgentRuntimeObservation(
                            capability.name(),
                            AgentRuntimeObservation.Status.PENDING_APPROVAL,
                            "Approval required",
                            Map.of("target", capability.name())
                    ));
                },
                (context, decision, taskId) -> {
                    Map<String, Object> payload = new java.util.LinkedHashMap<>(
                            context == null ? Map.of() : context.payload()
                    );
                    payload.putAll(decision.arguments());
                    return new AgentContext(payload);
                },
                (observation, approvalSatisfied, approvalId, state) -> observation,
                authorizationHandler
        );
    }

    private AgentRuntimeDecision decision() {
        return AgentRuntimeDecision.callAgent(
                "data-subset-masker",
                Map.of(
                        "tableSchema", "CREATE TABLE users(id BIGINT, email TEXT)",
                        "goal", "mask email",
                        "dryRun", false
                ),
                "explicit controlled call"
        );
    }

    private AgentRuntimeState state(AgentCapability capability) {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-07-10T00:00:00Z"),
                List.of(capability),
                List.of()
        );
        return new AgentRuntimeState(
                null,
                new AgentContext(Map.of("mode", "AGENT")),
                catalog,
                List.of(),
                0
        );
    }

    private AgentCapability controlledAgent() {
        return new AgentCapability(
                "data-subset-masker",
                AgentCapabilityType.TOOL_AGENT,
                "Controlled data masking agent",
                CapabilityProfile.AGENT,
                false,
                true,
                true,
                CapabilityAvailability.available(),
                Map.of(),
                List.of("data")
        );
    }
}
