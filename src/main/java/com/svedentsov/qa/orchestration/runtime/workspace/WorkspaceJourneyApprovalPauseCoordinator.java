package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.taskboard.AgentTaskExecutionHandler;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/** Persists one journey-specific approval pause without exposing its storage model. */
interface WorkspaceJourneyApprovalPauseCoordinator {

    String flowId();

    Mono<Void> waitForApproval(WaitCommand command);

    static String requireFlowId(String value) {
        String result = Objects.requireNonNull(value, "flowId").trim();
        if (!result.matches("[a-z0-9][a-z0-9._:-]{0,159}")) {
            throw new IllegalArgumentException("flowId is invalid");
        }
        return result;
    }

    record WaitCommand(
            String flowId,
            UUID pauseId,
            UUID taskId,
            String workerId,
            long fencingToken,
            String failureCode,
            AgentTaskExecutionHandler.Disposition disposition
    ) {
        public WaitCommand {
            flowId = requireFlowId(flowId);
            Objects.requireNonNull(pauseId, "pauseId");
            Objects.requireNonNull(taskId, "taskId");
            workerId = token(workerId, "workerId", 160);
            failureCode = token(failureCode, "failureCode", 160);
            if (!failureCode.matches("[A-Z0-9][A-Z0-9_:-]{0,159}")) {
                throw new IllegalArgumentException("failureCode is invalid");
            }
            Objects.requireNonNull(disposition, "disposition");
            if (disposition == AgentTaskExecutionHandler.Disposition.FAILED) {
                throw new IllegalArgumentException(
                        "FAILED disposition cannot be persisted as an approval wait");
            }
        }

        private static String token(String value, String field, int maxLength) {
            String result = Objects.requireNonNull(value, field).trim();
            if (result.isEmpty() || result.length() > maxLength) {
                throw new IllegalArgumentException(field + " is empty or too long");
            }
            return result;
        }
    }
}
