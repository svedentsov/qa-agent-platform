package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CancelRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.CommandResult;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.DeleteRun;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.ExpireDraft;
import com.svedentsov.qa.pushquality.domain.PushEvaluationCommandContracts.RetryTechnicalFailure;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Transactional command boundary for an existing Push Quality run.
 */
public interface PushEvaluationCommandPort {

    Mono<DeleteTarget> findDeleteTarget(UUID runId);

    Mono<CommandResult> cancel(CancelRun command);

    Mono<CommandResult> delete(DeleteRun command);

    Mono<CommandResult> expireDraft(ExpireDraft command);

    Mono<CommandResult> retryTechnicalFailure(RetryTechnicalFailure command);

    record DeleteTarget(
            UUID runId,
            UUID projectId,
            Integer profileVersion
    ) {

        public DeleteTarget {
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(projectId, "projectId");
            if (profileVersion != null && profileVersion < 1) {
                throw new IllegalArgumentException(
                        "profileVersion must be positive"
                );
            }
        }
    }
}
