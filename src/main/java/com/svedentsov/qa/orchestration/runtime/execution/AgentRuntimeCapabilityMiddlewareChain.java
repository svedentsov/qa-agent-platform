package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

final class AgentRuntimeCapabilityMiddlewareChain {

    private final List<AgentRuntimeMiddleware> middlewares;

    AgentRuntimeCapabilityMiddlewareChain(List<AgentRuntimeMiddleware> middlewares) {
        List<AgentRuntimeMiddleware> ordered = new ArrayList<>(middlewares == null ? List.of() : middlewares);
        AnnotationAwareOrderComparator.sort(ordered);
        this.middlewares = List.copyOf(ordered);
    }

    Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            AgentRuntimeMiddleware.RuntimeCapabilityExecution execution,
            Function<AgentRuntimeObservation, AgentRuntimeObservation> traceProjection,
            Function<AgentRuntimeObservation, AgentRuntimeObservation> artifactPolicy,
            Function<AgentRuntimeObservation, AgentRuntimeObservation> completionPolicy
    ) {
        Objects.requireNonNull(execution, "execution");
        AgentRuntimeMiddleware.RuntimeCapabilityExecution chain = execution;
        List<AgentRuntimeMiddleware> reversed = new ArrayList<>(middlewares);
        Collections.reverse(reversed);
        for (AgentRuntimeMiddleware middleware : reversed) {
            AgentRuntimeMiddleware.RuntimeCapabilityExecution next = chain;
            chain = () -> middleware.aroundCapabilityCall(decision, state, taskId, next);
        }
        return chain.execute()
                .switchIfEmpty(Mono.error(new IllegalStateException("Capability middleware chain returned no observation")))
                .map(traceProjection)
                .flatMap(observation -> Mono.fromCallable(() -> artifactPolicy.apply(observation))
                        .subscribeOn(Schedulers.boundedElastic()))
                .map(completionPolicy);
    }
}
