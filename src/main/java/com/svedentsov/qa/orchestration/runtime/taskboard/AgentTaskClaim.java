package com.svedentsov.qa.orchestration.runtime.taskboard;

/**
 * Результат успешного захвата задачи исполнителем вместе с действующей временной блокировкой.
 */
public record AgentTaskClaim(
        AgentTask task,
        AgentTaskLease lease
) {
}
