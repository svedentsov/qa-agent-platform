package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorExecutionContext.EvaluationCommand;
import com.svedentsov.qa.pushquality.application.PushConfigurableEvaluatorSelector.Selection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorResultContracts.EvaluatorResultEnvelope;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType.EVALUATOR_RERUN;
import static com.svedentsov.qa.pushquality.domain.PushEvaluatorScoringContracts.SemanticAuthority.ADVISORY;
import static com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy.BYPASS;
import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;

/** Executes exactly one audit-pinned evaluator version for one audit target. */
@Component
public final class PushEvaluatorRerunExecutor {

    private final PushEvaluatorProjectReferenceResolver references;
    private final PushConfigurableEvaluatorSelector selector;
    private final PushConfigurableEvaluatorExecutionService evaluator;

    public PushEvaluatorRerunExecutor(
        PushEvaluatorProjectReferenceResolver references,
        PushConfigurableEvaluatorSelector selector,
        PushConfigurableEvaluatorExecutionService evaluator
    ) {
        this.references = Objects.requireNonNull(references, "references");
        this.selector = Objects.requireNonNull(selector, "selector");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
    }

    /**
     * Executes one exact binding against source content loaded and frozen by
     * the operation worker. {@code targetId} is also the dedicated,
     * non-contributing EVALUATOR_RERUN row-evaluation anchor used by semantic
     * stage persistence; {@code sourceRowEvaluationId} remains provenance.
     */
    public Mono<EvaluatorResultEnvelope> execute(
        Command command,
        PushSemanticPlanningBudget budget
    ) {
        Command exact = Objects.requireNonNull(command, "command");
        PushSemanticPlanningBudget exactBudget = Objects.requireNonNull(
            budget,
            "budget"
        );
        validate(exact);
        return references.resolveMaterial(
                exact.projectId(),
                exact.material(),
                exact.item()
            )
            .switchIfEmpty(Mono.error(failure(
                "EVALUATOR_RERUN_REFERENCE_UNAVAILABLE"
            )))
            .flatMap(resolved -> {
                Selection selected = selector.selectMaterial(
                    exact.material(),
                    exact.item(),
                    resolved
                );
                if (!selected.enabledRuleCodes().equals(
                    Set.of(exact.evaluatorCode())
                )) {
                    return Mono.error(failure(
                        "EVALUATOR_RERUN_SELECTION_MISMATCH"
                    ));
                }
                EvaluationCommand runtimeCommand = new EvaluationCommand(
                    exact.projectId(),
                    exact.sourceRunId(),
                    exact.targetId(),
                    exact.approvalId(),
                    exact.configFingerprint(),
                    exact.item(),
                    Map.of(CONFIGURABLE_EVALUATOR_EXECUTE,
                        exact.taskVersions()),
                    exact.retentionDeadline(),
                    BYPASS,
                    EVALUATOR_RERUN,
                    exact.operationId(),
                    exact.material().executionPlan(),
                    null,
                    exact.material(),
                    Map.of()
                );
                return evaluator.evaluate(
                        runtimeCommand,
                        selected,
                        exactBudget,
                        ADVISORY
                    )
                    .map(result -> PushEvaluatorResultEnvelopeProjector
                        .projectMaterial(exact.material(), selected, result)
                        .stream()
                        .findFirst()
                        .orElseThrow(() -> failure(
                            "EVALUATOR_RERUN_RESULT_MISSING"
                        )));
            });
    }

    private static void validate(Command command) {
        if (command.material().bindings().size() != 1
            || !command.projectId().equals(command.material().projectId())
            || command.targetId().equals(command.sourceRowEvaluationId())
            || !command.targetId().toString().equals(
                command.item().itemRef()
            )
            || !command.contentHash().equals(command.item().contentHash())) {
            throw failure("EVALUATOR_RERUN_TARGET_MISMATCH");
        }
        var binding = command.material().bindings().getFirst();
        if (binding.taskType() != CONFIGURABLE_EVALUATOR_EXECUTE
            || !binding.evaluatorCode().equals(command.evaluatorCode())
            || !binding.evaluatorVersionId().equals(
                command.evaluatorVersionId()
            )
            || binding.evaluatorVersion() != command.evaluatorVersion()
            || !binding.definitionDigest().equals(command.definitionDigest())) {
            throw failure("EVALUATOR_RERUN_PINNED_BINDING_MISMATCH");
        }
        PushSemanticBatchVersions versions = command.taskVersions();
        if (!versions.evaluationProfileVersion().equals(
                "evaluator-version:" + command.evaluatorVersionId()
                    + ":" + command.evaluatorVersion()
            )
            || !versions.promptVersion().equals(
                command.material().promptLineage().promptVersion()
            )
            || !versions.promptDigest().equals(
                command.material().promptLineage().promptDigest()
            )
            || binding.executionConfiguration().mechanism()
                == com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism.LLM
                && (versions.resolvedInferenceManifest() == null
                || versions.resolvedInferenceManifest().taskType()
                    != CONFIGURABLE_EVALUATOR_EXECUTE)) {
            throw failure("EVALUATOR_RERUN_TASK_PINS_MISMATCH");
        }
    }

    private static PushQualityFailure failure(String code) {
        return new PushQualityFailure(UNPROCESSABLE_ENTITY, code);
    }

    /** Frozen operation and audit coordinates supplied by the trusted worker. */
    public record Command(
        UUID operationId,
        UUID targetId,
        UUID projectId,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID sourceRowEvaluationId,
        UUID approvalId,
        String configFingerprint,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String definitionDigest,
        String contentHash,
        PushEvaluatorExecutionMaterial material,
        PushSemanticBatchVersions taskVersions,
        Instant retentionDeadline,
        SemanticContentItem item
    ) {
        public Command {
            Objects.requireNonNull(operationId, "operationId");
            Objects.requireNonNull(targetId, "targetId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(sourceRunId, "sourceRunId");
            Objects.requireNonNull(sourceRowId, "sourceRowId");
            Objects.requireNonNull(sourceRowEvaluationId,
                "sourceRowEvaluationId");
            Objects.requireNonNull(approvalId, "approvalId");
            if (configFingerprint == null
                || !configFingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    "configFingerprint must be a lowercase SHA-256 hash"
                );
            }
            if (evaluatorCode == null
                || !evaluatorCode.matches("[A-Z][A-Z0-9_]{2,119}")) {
                throw new IllegalArgumentException(
                    "evaluatorCode must be a bounded machine code"
                );
            }
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            if (evaluatorVersion < 1) {
                throw new IllegalArgumentException(
                    "evaluatorVersion must be positive"
                );
            }
            requireHash(definitionDigest, "definitionDigest");
            requireHash(contentHash, "contentHash");
            Objects.requireNonNull(material, "material");
            Objects.requireNonNull(taskVersions, "taskVersions");
            Objects.requireNonNull(retentionDeadline, "retentionDeadline");
            Objects.requireNonNull(item, "item");
        }

        @Override
        public String toString() {
            return "PushEvaluatorRerunCommand[operationId=" + operationId
                + ", targetId=" + targetId + ", projectId=" + projectId
                + ", sourceRunId=" + sourceRunId + ", evaluatorCode="
                + evaluatorCode + ", evaluatorVersionId="
                + evaluatorVersionId + ", content=[REDACTED]]";
        }

        private static void requireHash(String value, String field) {
            if (value == null || !value.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException(
                    field + " must be a lowercase SHA-256 hash"
                );
            }
        }
    }
}
