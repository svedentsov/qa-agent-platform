package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolException;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolFailureCode;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolName;
import com.svedentsov.qa.orchestration.runtime.source.tool.SourceToolRuntimeService;
import com.svedentsov.qa.orchestration.observability.OrchestrationTelemetry;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** RuntimeCapabilityExecutor seam; catalog/provider/planner wiring is intentionally external. */
@Service
public class AgentRuntimeSourceCapabilityExecutor implements RuntimeCapabilityExecutor {

    private final SourceToolRuntimeService sourceToolRuntimeService;
    private final OrchestrationTelemetry telemetry;

    public AgentRuntimeSourceCapabilityExecutor(
            SourceToolRuntimeService sourceToolRuntimeService,
            OrchestrationTelemetry telemetry
    ) {
        this.sourceToolRuntimeService = Objects.requireNonNull(sourceToolRuntimeService, "sourceToolRuntimeService");
        this.telemetry = Objects.requireNonNull(telemetry, "telemetry");
    }

    @Override
    public Mono<AgentRuntimeObservation> execute(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        Mono<AgentRuntimeObservation> execution = Mono.defer(() -> {
            if (decision == null || decision.type() == null) {
                return Mono.just(sourceToolRuntimeService.failureObservation(null, new SourceToolException(
                        SourceToolFailureCode.INVALID_ARGUMENTS,
                        "A source tool decision is required.",
                        "decision"
                )));
            }
            AgentRuntimeCorrelationIds correlation = state == null
                    ? null
                    : AgentRuntimeCorrelationIds.from(state.context());
            if (correlation == null || taskId == null || !taskId.equals(correlation.taskId())) {
                return Mono.just(sourceToolRuntimeService.failureObservation(null, new SourceToolException(
                        SourceToolFailureCode.CORRELATION_REQUIRED,
                        "The runtime task coordinate does not match the source tool call.",
                        "correlation"
                )));
            }
            SourceToolName tool = SourceToolName.from(decision.type().name());
            return sourceToolRuntimeService.execute(
                    tool,
                    AgentRuntimeDecisionArgumentsSnapshot.from(decision).values(),
                    state
            );
        }).onErrorResume(error -> Mono.just(
                sourceToolRuntimeService.failureObservation(null, error)
        ));
        String correlation = state == null || state.context() == null ? null : state.context().traceId();
        return telemetry.observeMono(OrchestrationTelemetry.Operation.SOURCE_RESOLUTION, correlation, execution);
    }
}
