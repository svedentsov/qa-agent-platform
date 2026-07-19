package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilityMiddlewareChainTest {

    @Test
    void executesAllMandatoryPostProcessingStagesInStableOrder() {
        List<String> trace = new ArrayList<>();
        AgentRuntimeMiddleware first = middleware("first", trace);
        AgentRuntimeMiddleware second = middleware("second", trace);
        AgentRuntimeCapabilityMiddlewareChain chain = new AgentRuntimeCapabilityMiddlewareChain(List.of(first, second));

        AgentRuntimeObservation result = chain.execute(
                AgentRuntimeDecision.finalAnswer("answer"), null, null,
                () -> Mono.fromSupplier(() -> { trace.add("execute"); return observation(); }),
                value -> { trace.add("trace"); return value; },
                value -> { trace.add("artifact"); return value; },
                value -> { trace.add("completion"); return value; }
        ).block();

        assertThat(result).isNotNull();
        assertThat(trace).containsExactly(
                "first-before", "second-before", "execute", "second-after", "first-after",
                "trace", "artifact", "completion");
    }

    @Test
    void emptyExecutionFailsClosedInsteadOfSkippingEvidencePipeline() {
        AgentRuntimeCapabilityMiddlewareChain chain = new AgentRuntimeCapabilityMiddlewareChain(List.of());
        Mono<AgentRuntimeObservation> result = chain.execute(
                AgentRuntimeDecision.finalAnswer("answer"), null, null, Mono::empty,
                value -> value, value -> value, value -> value);

        assertThatThrownBy(result::block)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no observation");
    }

    private AgentRuntimeMiddleware middleware(String name, List<String> trace) {
        return new AgentRuntimeMiddleware() {
            @Override
            public Mono<AgentRuntimeObservation> aroundCapabilityCall(
                    AgentRuntimeDecision decision,
                    com.svedentsov.qa.orchestration.runtime.AgentRuntimeState state,
                    java.util.UUID taskId,
                    RuntimeCapabilityExecution next
            ) {
                return Mono.defer(() -> {
                    trace.add(name + "-before");
                    return next.execute().doOnSuccess(ignored -> trace.add(name + "-after"));
                });
            }
        };
    }

    private AgentRuntimeObservation observation() {
        return new AgentRuntimeObservation("test", AgentRuntimeObservation.Status.SUCCESS, "ok", Map.of());
    }
}
