package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeDeadline;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Objects;

/** Applies one injected clock consistently to every stage of a runtime turn. */
@Component
class AgentRuntimeDeadlineGuard {
    private final OrchestrationTimeSource timeSource;

    AgentRuntimeDeadlineGuard(OrchestrationTimeSource timeSource) {
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    AgentRuntimeDeadline resolve(AgentRuntimeState state, int maxDurationSeconds) {
        return AgentRuntimeDeadline.resolve(
                state == null ? null : state.context(),
                Math.max(1, maxDurationSeconds),
                timeSource.now()
        );
    }

    <T> Mono<T> enforce(AgentRuntimeState state, Mono<T> source, String stage) {
        return AgentRuntimeDeadline.from(state)
                .map(deadline -> enforce(deadline, source, stage))
                .orElse(source);
    }

    <T> Mono<T> enforce(AgentRuntimeDeadline deadline, Mono<T> source, String stage) {
        AgentRuntimeDeadline required = Objects.requireNonNull(deadline, "deadline");
        Objects.requireNonNull(source, "source");
        return Mono.defer(() -> {
            Duration remaining = required.remaining(timeSource.now());
            if (remaining.isZero()) {
                return Mono.error(required.exceeded(stage));
            }
            return source.timeout(remaining, Mono.error(required.exceeded(stage)));
        });
    }
}
