package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeAgentCallExecutorTest {

    @Mock
    private AgentPipelineExecutionService orchestratorService;

    @Mock
    private CustomAgentRuntimeService customAgentRuntimeService;

    @Test
    void executeInvokesSystemAgentWithRuntimeContextFactory() {
        AgentRuntimeAgentCallExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("root-cause-analyzer", false));
        UUID taskId = UUID.randomUUID();
        when(orchestratorService.runSingleAgent(eq("root-cause-analyzer"), any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "root-cause-analyzer",
                        AgentResult.Status.SUCCESS,
                        "Generic summary",
                        Map.of("answer", "RCA complete")
                )));

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.callAgent("root-cause-analyzer", Map.of("query", "Find RCA"), "direct call"),
                        state,
                        taskId
                ))
                .assertNext(observation -> {
                    assertThat(observation.capabilityName()).isEqualTo("root-cause-analyzer");
                    assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.SUCCESS);
                    assertThat(observation.summary()).isEqualTo("RCA complete");
                    assertThat(observation.details()).containsEntry("agentName", "root-cause-analyzer");
                })
                .verifyComplete();

        ArgumentCaptor<AgentContext> contextCaptor = ArgumentCaptor.forClass(AgentContext.class);
        verify(orchestratorService).runSingleAgent(eq("root-cause-analyzer"), contextCaptor.capture());
        assertThat(contextCaptor.getValue().payload())
                .containsEntry("runtimeContextCreated", true)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("taskId", taskId);
    }

    @Test
    void executeMarksExplicitAgentCallAsTerminalAnswer() {
        AgentRuntimeAgentCallExecutor executor = executor();
        AgentRuntimeState state = state(systemAgent("bug-report-summarizer", false));
        UUID taskId = UUID.randomUUID();
        when(orchestratorService.runSingleAgent(eq("bug-report-summarizer"), any(AgentContext.class)))
                .thenReturn(Mono.just(new AgentResult(
                        "bug-report-summarizer",
                        AgentResult.Status.SUCCESS,
                        "Bug summary complete",
                        Map.of()
                )));

        StepVerifier.create(executor.execute(
                        AgentRuntimeDecision.callAgent(
                                "bug-report-summarizer",
                                Map.of(
                                        "rawReportText", "Title: Password reset link expires immediately.",
                                        "explicitAgentCall", true,
                                        "terminalAnswer", true,
                                        "terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS"
                                ),
                                "explicit direct call"
                        ),
                        state,
                        taskId
                ))
                .assertNext(observation -> assertThat(observation.details())
                        .containsEntry("terminalAnswer", true)
                        .containsEntry("terminalAnswerReason", "EXPLICIT_AGENT_CALL_SUCCESS")
                        .containsEntry("explicitAgentCall", true))
                .verifyComplete();
    }

    private AgentRuntimeAgentCallExecutor executor() {
        return new AgentRuntimeAgentCallExecutor(
                orchestratorService,
                customAgentRuntimeService,
                (capability, decision, state, taskId) -> Mono.just(new AgentRuntimeObservation(
                        "CALL_AGENT",
                        AgentRuntimeObservation.Status.PENDING_APPROVAL,
                        "Нужно подтверждение вызова агента.",
                        Map.of("target", capability.name(), "taskId", taskId.toString())
                )),
                (context, decision, taskId) -> new AgentContext(Map.of(
                        "runtimeContextCreated", true,
                        "target", decision.target(),
                        "taskId", taskId
                )),
                (observation, approvalSatisfied, approvalId, state) -> observation
        );
    }

    private AgentRuntimeState state(AgentCapability capability) {
        AgentCapabilityCatalog catalog = new AgentCapabilityCatalog(
                1,
                CapabilityProfile.AGENT,
                Instant.parse("2026-06-30T00:00:00Z"),
                List.of(capability),
                List.of()
        );
        return new AgentRuntimeState(null, null, catalog, List.of(), 0);
    }

    private AgentCapability systemAgent(String name, boolean requiresApproval) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "System agent " + name,
                CapabilityProfile.AGENT,
                !requiresApproval,
                requiresApproval,
                requiresApproval,
                CapabilityAvailability.available(),
                Map.of("source", "test"),
                List.of("agent")
        );
    }
}
