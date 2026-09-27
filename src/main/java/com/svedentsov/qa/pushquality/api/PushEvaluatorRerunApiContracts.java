package com.svedentsov.qa.pushquality.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Operation;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Status;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.Target;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRerunContracts.TargetKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** HTTP request/response values for evaluator-only rerun operations. */
public final class PushEvaluatorRerunApiContracts {

    private PushEvaluatorRerunApiContracts() {
    }

    public record TargetRequest(
        @NotNull TargetKind kind
    ) {
        public Target toDomain() {
            return new Target(kind);
        }
    }

    public record CreateRequest(
        @NotBlank String evaluatorCode,
        @NotNull @Valid TargetRequest target
    ) {
    }

    public record LatestRerun(
        UUID operationId,
        Status status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt
    ) {
        public LatestRerun {
            operationId = Objects.requireNonNull(operationId, "operationId");
            status = Objects.requireNonNull(status, "status");
            if (targetCount < 1 || completedCount < 0 || failedCount < 0
                || completedCount + failedCount > targetCount) {
                throw new IllegalArgumentException("rerun counters are invalid");
            }
        }

        public static LatestRerun from(Operation operation) {
            return new LatestRerun(
                operation.operationId(), operation.status(),
                operation.targetCount(), operation.completedCount(),
                operation.failedCount(), operation.completedAt()
            );
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RowLatestRerun(
        UUID operationId,
        Status status,
        int targetCount,
        int completedCount,
        int failedCount,
        Instant completedAt,
        EvaluatorResultEnvelope result
    ) {
        public RowLatestRerun {
            operationId = Objects.requireNonNull(operationId, "operationId");
            status = Objects.requireNonNull(status, "status");
            if (targetCount < 1 || completedCount < 0 || failedCount < 0
                || completedCount + failedCount > targetCount) {
                throw new IllegalArgumentException("rerun counters are invalid");
            }
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OperationResponse(
        UUID operationId,
        UUID sourceRunId,
        String evaluatorCode,
        Target target,
        Status status,
        int targetCount,
        int completedCount,
        int failedCount,
        UUID pinnedEvaluatorVersionId,
        Instant completedAt,
        String statusUrl
    ) {
        public OperationResponse {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(sourceRunId, "sourceRunId");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(pinnedEvaluatorVersionId, "pinnedEvaluatorVersionId");
        }

        public static OperationResponse from(Operation operation) {
            return new OperationResponse(
                operation.operationId(), operation.sourceRunId(),
                operation.evaluatorCode(), operation.target(),
                operation.status(), operation.targetCount(),
                operation.completedCount(), operation.failedCount(),
                operation.pinnedEvaluatorVersionId(), operation.completedAt(),
                "/api/v1/push-evaluations/" + operation.sourceRunId()
                    + "/evaluator-reruns/" + operation.operationId()
            );
        }
    }
}
