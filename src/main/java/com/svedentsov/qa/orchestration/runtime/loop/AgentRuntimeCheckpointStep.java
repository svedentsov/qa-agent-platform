package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptFailureCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

/** Durable checkpoint/terminal persistence step; disabled mode is an explicit identity adapter. */
@Slf4j
@Component
class AgentRuntimeCheckpointStep implements AgentRuntimeRunJournal {
    private final AgentRuntimeTranscriptService transcript;
    private final AgentWorkflowProperties properties;

    @Autowired
    AgentRuntimeCheckpointStep(AgentRuntimeTranscriptService transcript, AgentWorkflowProperties properties) {
        this.transcript = transcript;
        this.properties = properties;
    }

    public Mono<AgentRuntimeState> begin(AgentRuntimeState state) {
        return transcript == null ? Mono.just(state) : transcript.begin(state);
    }

    public Mono<Void> decision(AgentRuntimeCorrelationIds correlation, AgentRuntimeDecision decision, int iteration) {
        return transcript == null ? Mono.empty() : transcript.checkpointDecision(correlation, decision, iteration).then();
    }

    public Mono<AgentRuntimeObservation> observation(AgentRuntimeCorrelationIds correlation, AgentRuntimeDecision decision,
                                               AgentRuntimeObservation observation, int iteration, int nextAgentCalls) {
        return transcript == null ? Mono.just(observation) : transcript.checkpointObservation(
                correlation, decision, observation, iteration, nextAgentCalls);
    }

    public Mono<AgentRuntimeObservation> plannerFailure(AgentRuntimeCorrelationIds correlation,
                                                  AgentRuntimeObservation observation, int iteration) {
        return transcript == null ? Mono.just(observation) : transcript.checkpointPlannerFailure(
                correlation, observation, iteration, null, providerFailure(observation));
    }

    public Mono<AgentRuntimeResult> complete(AgentRuntimeCorrelationIds correlation, AgentRuntimeResult result) {
        return transcript == null ? Mono.just(result) : transcript.complete(correlation, result);
    }

    public Mono<AgentRuntimeResult> completeAfterDeadline(AgentRuntimeCorrelationIds correlation, AgentRuntimeResult result) {
        if (transcript == null) return Mono.just(result);
        Duration grace = Duration.ofMillis(Math.min(30_000L,
                Math.max(1, properties.getRuntimeTerminalPersistenceGraceMillis())));
        return transcript.complete(correlation, result)
                .timeout(grace)
                .onErrorMap(TimeoutException.class, error -> {
                    log.error("Native runtime terminal persistence exceeded cleanup grace: runId={}, status={}",
                            correlation == null ? null : correlation.runId(),
                            result == null || result.status() == null ? "UNKNOWN" : result.status().name());
                    return new AgentRuntimeTranscriptException(
                            AgentRuntimeTranscriptFailureCode.REPOSITORY_UNAVAILABLE,
                            "Native runtime terminal persistence exceeded cleanup grace.",
                            error
                    );
                });
    }

    private boolean providerFailure(AgentRuntimeObservation observation) {
        if (observation == null || observation.details() == null) return false;
        Object code = observation.details().get("repairCode");
        return code != null && code.toString().toUpperCase(Locale.ROOT).startsWith("PROVIDER_");
    }
}
