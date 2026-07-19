package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.FindingPackage;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.exploratory.ExploratoryContracts.HumanReviewClaim;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Будущая граница отдельного API/UI ручной проверки J4.
 * В локальной браузерной сборке намеренно нет реализации по умолчанию.
 */
public interface J4HumanReviewClaimSource {
    Mono<HumanReviewClaim> claim(ClaimCommand command);

    record ClaimCommand(
            UUID workspaceRunId,
            UUID reviewStepId,
            FindingPackage findings
    ) {
        public ClaimCommand {
            Objects.requireNonNull(workspaceRunId, "workspaceRunId");
            Objects.requireNonNull(reviewStepId, "reviewStepId");
            Objects.requireNonNull(findings, "findings");
        }
    }
}
