package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeLoopDirectivePolicyTest {

    @Test
    void plainFirstTurnWithoutExternalInputsCanFinishWithoutWorkflowFallback() {
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(null);

        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request("Explain this code"), 0, List.of())))
                .isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void missingQueryDoesNotInventAnExternalSideEffectOrRuntimeCall(String query) {
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());

        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(query), 0, List.of())))
                .isTrue();
    }

    @Test
    void preconditionsFailClosedIndependently() {
        AgentWorkflowProperties disabled = new AgentWorkflowProperties();
        disabled.setRuntimeModelPlannerEnabled(false);
        AgentRuntimeLoopDirectivePolicy disabledPolicy = new AgentRuntimeLoopDirectivePolicy(disabled);
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());
        UniversalRequest request = request("Explain this code");
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "tool", AgentRuntimeObservation.Status.SUCCESS, "done", Map.of());
        AgentRuntimeState nullObservations = mock(AgentRuntimeState.class);
        when(nullObservations.iteration()).thenReturn(0);
        when(nullObservations.observations()).thenReturn(null);
        when(nullObservations.request()).thenReturn(request);

        assertThat(disabledPolicy.shouldFinishWithoutWorkflowFallback(state(request, 0, List.of()))).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(null)).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request, 1, List.of()))).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(nullObservations)).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request, 0, List.of(observation)))).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(new AgentRuntimeState(
                null, null, null, List.of(), 0))).isFalse();
    }

    @Test
    void anyExplicitInputKeepsTheWorkflowFallbackAvailable() {
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());
        AgentInvocationDto mention = new AgentInvocationDto(
                "agent", "Agent", "desc", null, null, List.of(), false);

        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(
                "Explain", List.of(mention), null, null), 0, List.of()))).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(
                "Explain", null, List.of(id("file")), null), 0, List.of()))).isFalse();
        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(
                "Explain", null, null, List.of(id("page"))), 0, List.of()))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE the draft",
            "please remove the attachment",
            "archive this run",
            "create jira for the defect",
            "create ticket for the defect",
            "apply change now",
            "update field priority",
            "удали запись",
            "архив отчёта",
            "создай задачу для QA",
            "создай тикет на баг",
            "измени поле status"
    })
    void externalSideEffectIntentRequiresTheWorkflowFallback(String query) {
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());

        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(query), 0, List.of())))
                .isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/agent root-cause-analyzer",
            "call agent root-cause-analyzer",
            "delegate task to the tester",
            "use session_search",
            "open skill_view",
            "run pipeline release",
            "вызови агента root-cause-analyzer",
            "делегируй это QA",
            "поиск по сессии test"
    })
    void explicitRuntimeCallRequiresTheWorkflowFallback(String query) {
        AgentRuntimeLoopDirectivePolicy policy = new AgentRuntimeLoopDirectivePolicy(new AgentWorkflowProperties());

        assertThat(policy.shouldFinishWithoutWorkflowFallback(state(request(query), 0, List.of())))
                .isFalse();
    }

    private static AgentRuntimeState state(
            UniversalRequest request,
            int iteration,
            List<AgentRuntimeObservation> observations
    ) {
        return new AgentRuntimeState(request, null, null, observations, iteration);
    }

    private static UniversalRequest request(String query) {
        return request(query, null, null, null);
    }

    private static UniversalRequest request(
            String query,
            List<AgentInvocationDto> mentions,
            List<UUID> fileIds,
            List<UUID> knowledgePageIds
    ) {
        return new UniversalRequest(
                query, id("session"), null, null, null, null, null,
                fileIds, knowledgePageIds, null, mentions, "model", InteractionMode.AGENT,
                id("client-turn"));
    }

    private static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }
}
