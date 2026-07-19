package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Extension point for tasks whose terminal state must be committed by a stricter
 * domain protocol than the generic task-board update.
 */
public interface AgentTaskExecutionResultHandler {

    boolean supports(AgentTask task);

    Mono<AgentTask> persistResult(
            AgentTask task,
            String workerId,
            Long fencingToken,
            AgentRuntimeResult result,
            Map<String, Object> resultPayload
    );

    Mono<AgentTask> persistFailure(
            AgentTask task,
            String workerId,
            Long fencingToken,
            Throwable failure,
            Map<String, Object> failurePayload
    );
}
