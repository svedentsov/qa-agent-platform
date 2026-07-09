package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AgentRuntimeRagCapabilityExecutorTest {

    @Mock
    private AgentRuntimeRagService ragService;

    @Test
    void executeDelegatesToRuntimeRagServiceWithoutChangingObservation() {
        AgentRuntimeRagCapabilityExecutor executor = new AgentRuntimeRagCapabilityExecutor(ragService);
        AgentRuntimeDecision decision = AgentRuntimeDecision.callRag(Map.of("query", "marker facts"), "need evidence");
        AgentRuntimeState state = new AgentRuntimeState(null, null, null, List.of(), 0);
        AgentRuntimeObservation expected = new AgentRuntimeObservation(
                "CALL_RAG",
                AgentRuntimeObservation.Status.SUCCESS,
                "RAG context loaded",
                Map.of("sourceCount", 2)
        );
        when(ragService.retrieve(decision, state)).thenReturn(Mono.just(expected));

        StepVerifier.create(executor.execute(decision, state))
                .expectNext(expected)
                .verifyComplete();

        verify(ragService).retrieve(same(decision), same(state));
    }
}
