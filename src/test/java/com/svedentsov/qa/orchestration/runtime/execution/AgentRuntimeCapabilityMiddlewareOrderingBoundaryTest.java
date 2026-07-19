package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeCapabilityMiddlewareOrderingBoundaryTest {

    @Test
    void chainUsesDeclaredOrderInsteadOfInjectionOrder() {
        List<String> trace = new ArrayList<>();
        AgentRuntimeMiddleware outer = ordered("outer", -100, trace);
        AgentRuntimeMiddleware inner = ordered("inner", 100, trace);
        AgentRuntimeCapabilityMiddlewareChain chain = new AgentRuntimeCapabilityMiddlewareChain(
                List.of(inner, outer)
        );

        AgentRuntimeObservation result = chain.execute(
                AgentRuntimeDecision.finalAnswer("answer"),
                null,
                null,
                () -> Mono.fromSupplier(() -> {
                    trace.add("execute");
                    return observation();
                }),
                value -> value,
                value -> value,
                value -> value
        ).block();

        assertThat(result).isNotNull();
        assertThat(trace).containsExactly(
                "outer-before",
                "inner-before",
                "execute",
                "inner-after",
                "outer-after"
        );
    }

    private AgentRuntimeMiddleware ordered(String name, int order, List<String> trace) {
        return new OrderedMiddleware(name, order, trace);
    }

    private AgentRuntimeObservation observation() {
        return new AgentRuntimeObservation(
                "test",
                AgentRuntimeObservation.Status.SUCCESS,
                "ok",
                Map.of()
        );
    }

    private record OrderedMiddleware(String label, int order, List<String> trace)
            implements AgentRuntimeMiddleware, Ordered {

        @Override
        public int getOrder() {
            return order;
        }

        @Override
        public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                AgentRuntimeDecision decision,
                AgentRuntimeState state,
                UUID taskId,
                RuntimeCapabilityExecution next
        ) {
            return Mono.defer(() -> {
                trace.add(label + "-before");
                return next.execute().doOnSuccess(ignored -> trace.add(label + "-after"));
            });
        }
    }
}
