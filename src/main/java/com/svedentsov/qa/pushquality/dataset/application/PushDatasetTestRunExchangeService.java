package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushScoreExplanationService;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort.GoldenEvaluatorTraceBinding;
import com.svedentsov.qa.pushquality.domain.PushScoreExplanationContracts.SemanticExchange;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_DATASET_READ;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.BAD_REQUEST;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.NOT_FOUND;

/**
 * Project-scoped Golden read boundary for the exact evaluator exchange.
 *
 * <p>The dataset repository only returns a binding after it has proved the
 * Golden purpose, operational-run scope, persisted evaluator result membership
 * and canonical attempt identity. The score explanation service remains the
 * sole renderer and enforces the private trace permission.</p>
 */
@Service
public final class PushDatasetTestRunExchangeService {

    private static final String EVALUATOR_CODE_PATTERN =
        "[A-Z][A-Z0-9_]{2,159}";

    private final PushProjectScopeAuthorizer projects;
    private final PermissionDecisionService permissions;
    private final PushDatasetTestRunPort runs;
    private final PushScoreExplanationService explanations;

    public PushDatasetTestRunExchangeService(
        PushProjectScopeAuthorizer projects,
        PermissionDecisionService permissions,
        PushDatasetTestRunPort runs,
        PushScoreExplanationService explanations
    ) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.runs = Objects.requireNonNull(runs, "runs");
        this.explanations = Objects.requireNonNull(explanations, "explanations");
    }

    public Mono<SemanticExchange> exchange(
        UUID projectId,
        UUID runId,
        UUID itemId,
        String evaluatorCode
    ) {
        return Mono.defer(() -> projects.requireProjectAccess(projectId))
            .then(Mono.defer(() -> permissions.require(
                PUSH_QUALITY_DATASET_READ
            )))
            .then(Mono.defer(() -> validateEvaluatorCode(evaluatorCode)))
            .then(Mono.defer(() -> runs.findGoldenEvaluatorTraceBinding(
                projectId, runId, itemId, evaluatorCode
            )))
            .filter(binding -> exactRequest(
                binding, projectId, runId, itemId, evaluatorCode
            ))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                NOT_FOUND,
                "PUSH_DATASET_GOLDEN_TRACE_NOT_FOUND"
            )))
            .flatMap(binding -> explanations.exchange(
                binding.operationalRunId(),
                binding.operationalRowId(),
                binding.rowEvaluationId(),
                binding.stageAttemptId()
            ));
    }

    private static Mono<Void> validateEvaluatorCode(String evaluatorCode) {
        if (evaluatorCode == null
            || !evaluatorCode.matches(EVALUATOR_CODE_PATTERN)) {
            return Mono.error(new PushQualityFailure(
                BAD_REQUEST,
                "PUSH_DATASET_EVALUATOR_CODE_INVALID"
            ));
        }
        return Mono.empty();
    }

    private static boolean exactRequest(
        GoldenEvaluatorTraceBinding binding,
        UUID projectId,
        UUID runId,
        UUID itemId,
        String evaluatorCode
    ) {
        return binding != null
            && projectId.equals(binding.projectId())
            && runId.equals(binding.testRunId())
            && itemId.equals(binding.itemId())
            && evaluatorCode.equals(binding.evaluatorCode());
    }
}
