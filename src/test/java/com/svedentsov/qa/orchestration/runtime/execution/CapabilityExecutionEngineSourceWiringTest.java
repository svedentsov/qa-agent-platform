package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CapabilityExecutionEngineSourceWiringTest {

    @Test
    void allFourSourceDecisionsUseOneSharedStrictExecutor() {
        AgentRuntimeSourceCapabilityExecutor sourceExecutor = mock(
                AgentRuntimeSourceCapabilityExecutor.class
        );
        CapabilityExecutionEngine engine = CapabilityExecutionEngineTestFactory.createWithSource(
                mock(AgentPipelineExecutionService.class),
                mock(AgentRuntimeRagService.class),
                mock(CustomAgentRuntimeService.class),
                mock(AgentSubtaskService.class),
                sourceExecutor
        );
        UUID taskId = UUID.randomUUID();
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(Map.of()),
                null,
                List.of(),
                0
        );
        when(sourceExecutor.execute(any(), eq(state), eq(taskId)))
                .thenAnswer(invocation -> {
                    AgentRuntimeDecision decision = invocation.getArgument(0);
                    return Mono.just(new AgentRuntimeObservation(
                            decision.type().name(),
                            AgentRuntimeObservation.Status.SUCCESS,
                            "ok",
                            Map.of("wired", true)
                    ));
                });
        for (AgentRuntimeDecisionType type : List.of(
                AgentRuntimeDecisionType.SOURCE_LIST,
                AgentRuntimeDecisionType.SOURCE_RESOLVE,
                AgentRuntimeDecisionType.SOURCE_READ,
                AgentRuntimeDecisionType.SOURCE_SEARCH
        )) {
            AgentRuntimeDecision decision = new AgentRuntimeDecision(
                    type,
                    null,
                    Map.of(),
                    "source"
            );
            StepVerifier.create(engine.execute(decision, state, taskId))
                    .assertNext(observation -> {
                        assertThat(observation.capabilityName()).isEqualTo(type.name());
                        assertThat(observation.details()).containsEntry("wired", true);
                    })
                    .verifyComplete();
        }

        verify(sourceExecutor, times(4)).execute(any(), eq(state), eq(taskId));
    }
}
