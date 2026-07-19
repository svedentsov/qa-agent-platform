package com.svedentsov.qa.orchestration.runtime.taskboard;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import reactor.core.publisher.Mono;

/**
 * Typed extension point for tasks that must not be delegated to the generic agent runtime.
 */
public interface AgentTaskExecutionHandler {

    boolean supports(AgentTask task);

    Mono<AgentRuntimeResult> execute(AgentTask task, String workerId);

    /** Stable, non-secret failure contract persisted by the task board. */
    interface Failure {

        String failureCode();

        Disposition disposition();
    }

    enum Disposition {
        BLOCKED,
        NOT_EVALUATED,
        FAILED
    }
}
