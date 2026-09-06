package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticStagePlanner.PlanningContext;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts.Publication;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable request context shared by configurable evaluator executions.
 */
public final class PushConfigurableEvaluatorExecutionContext {

    private static final String HASH_PATTERN = "[0-9a-f]{64}";

    private PushConfigurableEvaluatorExecutionContext() {
    }

    static PlanningContext planningContext(
        EvaluationCommand command,
        Map<String, PushSemanticResolvedInferenceManifest.Manifest> resolvedInference
    ) {
        EvaluationCommand required = Objects.requireNonNull(
            command,
            "command"
        );
        return new PlanningContext(
            required.projectId(),
            required.runId(),
            required.evaluationSubjectType(),
            required.evaluationSubjectId(),
            required.configFingerprint(),
            required.taskVersions(),
            required.retentionDeadline(),
            required.executionPlan(),
            resolvedInference,
            required.savedVersionMaterial(),
            required.frozenInferenceManifests()
        );
    }

    static boolean validAccess(
        EvaluationCommand command,
        PushSemanticStagePlanner.PlannedCall call,
        PushSemanticBatchAccess access
    ) {
        if (access == null
            || call.taskType()
            != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            || !(call.batchCommand().taskInput()
            instanceof ConfigurableEvaluatorTaskInput input)
            || call.batchCommand().evaluationSubjectType()
            != command.evaluationSubjectType()
            || !command.projectId().equals(
            call.batchCommand().projectId()
        )
            || !command.runId().equals(call.batchCommand().runId())
            || !command.evaluationSubjectId().equals(
            call.batchCommand().evaluationSubjectId()
        )
            || !command.configFingerprint().equals(
            call.batchCommand().configFingerprint()
        )
            || !command.retentionDeadline().equals(
            call.batchCommand().retentionDeadline()
        )
            || !call.batchCommand().versions().resolvedFrom(
                command.taskVersions().get(call.taskType())
            )) {
            return false;
        }
        List<ExpectedReference> references = input.items().stream()
            .map(item -> new ExpectedReference(
                item.itemRef(),
                item.contentHash(),
                null
            ))
            .toList();
        return access.projectId().equals(command.projectId())
            && access.runId().equals(command.runId())
            && access.evaluationSubjectType()
            == command.evaluationSubjectType()
            && access.evaluationSubjectId().equals(
            command.evaluationSubjectId()
        )
            && access.taskType()
            == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && access.configFingerprint().equals(
            command.configFingerprint()
        )
            && access.taskInputFingerprint().equals(
            PushSemanticTaskInputFingerprint.digest(input)
        )
            && access.versions().equals(call.batchCommand().versions())
            && access.retentionDeadline().equals(
            command.retentionDeadline().truncatedTo(
                java.time.temporal.ChronoUnit.MICROS
            )
        )
            && access.expectedReferences().equals(references)
            && PushSemanticTaskInputBindingPolicy.matches(
            input,
            command.item()
        );
    }

    public record EvaluationCommand(
        UUID projectId,
        UUID runId,
        UUID rowEvaluationId,
        UUID approvalId,
        String configFingerprint,
        SemanticContentItem item,
        Map<SemanticTaskType, PushSemanticBatchVersions> taskVersions,
        Instant retentionDeadline,
        SemanticCachePolicy semanticCachePolicy,
        EvaluationSubjectType evaluationSubjectType,
        UUID evaluationSubjectId,
        PushEvaluatorExecutionPlan evaluatorPlan,
        Publication evaluatorPublication,
        PushEvaluatorExecutionMaterial savedVersionMaterial,
        Map<String, PushSemanticResolvedInferenceManifest.Manifest>
            frozenInferenceManifests
    ) implements PushSemanticEvaluationCommand {

        public EvaluationCommand {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(rowEvaluationId, "rowEvaluationId");
            Objects.requireNonNull(approvalId, "approvalId");
            if (configFingerprint == null
                || !configFingerprint.matches(HASH_PATTERN)) {
                throw new IllegalArgumentException(
                    "configFingerprint must be a lowercase SHA-256 hash"
                );
            }
            item = Objects.requireNonNull(item, "item");
            EnumMap<SemanticTaskType, PushSemanticBatchVersions> copy =
                new EnumMap<>(SemanticTaskType.class);
            copy.putAll(Objects.requireNonNull(
                taskVersions,
                "taskVersions"
            ));
            evaluatorPlan = Objects.requireNonNull(
                evaluatorPlan,
                "evaluatorPlan"
            );
            if (!copy.keySet().equals(Set.copyOf(evaluatorPlan.taskTypes()))
                || copy.values().stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                    "task versions must cover the exact evaluator plan"
                );
            }
            taskVersions = Map.copyOf(copy);
            retentionDeadline = Objects.requireNonNull(
                retentionDeadline,
                "retentionDeadline"
            );
            semanticCachePolicy = Objects.requireNonNull(
                semanticCachePolicy,
                "semanticCachePolicy"
            );
            evaluationSubjectType = Objects.requireNonNull(
                evaluationSubjectType,
                "evaluationSubjectType"
            );
            evaluationSubjectId = Objects.requireNonNull(
                evaluationSubjectId,
                "evaluationSubjectId"
            );
            if (evaluatorPublication != null
                && (!projectId.equals(evaluatorPublication.projectId())
                || !evaluatorPlan.digest().equals(
                    evaluatorPublication.executionPlanDigest()
                ))) {
                throw new IllegalArgumentException(
                    "Evaluator publication does not match the execution plan"
                );
            }
            if (savedVersionMaterial != null
                && (evaluatorPublication != null
                || savedVersionMaterial.bindings().size() != 1
                || !projectId.equals(savedVersionMaterial.projectId())
                || !evaluatorPlan.equals(savedVersionMaterial.executionPlan())
                || !copy.get(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE).promptVersion()
                    .equals(savedVersionMaterial.promptLineage().promptVersion())
                || !copy.get(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE).promptDigest()
                    .equals(savedVersionMaterial.promptLineage().promptDigest()))) {
                throw new IllegalArgumentException(
                    "Saved-version execution requires one exact material without a publication"
                );
            }
            frozenInferenceManifests = Map.copyOf(Objects.requireNonNull(
                frozenInferenceManifests,
                "frozenInferenceManifests"
            ));
            if (!frozenInferenceManifests.isEmpty()) {
                if (evaluatorPublication == null
                    || frozenInferenceManifests.values().stream().anyMatch(
                        manifest -> manifest == null
                            || manifest.taskType()
                            != SemanticTaskType
                            .CONFIGURABLE_EVALUATOR_EXECUTE
                    )) {
                    throw new IllegalArgumentException(
                        "Frozen inference requires one exact publication"
                    );
                }
                Set<String> expected = evaluatorPublication.bindings().stream()
                    .filter(binding -> binding.executionConfiguration()
                        .mechanism()
                        == com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorPromptContracts.ExecutionMechanism.LLM)
                    .map(binding -> "evaluator-version:"
                        + binding.evaluatorVersionId() + ":"
                        + binding.evaluatorVersion())
                    .collect(java.util.stream.Collectors.toSet());
                if (!frozenInferenceManifests.keySet().equals(expected)) {
                    throw new IllegalArgumentException(
                        "Frozen inference does not cover the publication"
                    );
                }
            }
        }

        /**
         * Exact immutable evaluator plan for this request.
         */
        public PushEvaluatorExecutionPlan executionPlan() {
            return evaluatorPlan;
        }

        @Override
        public String toString() {
            return "EvaluationCommand[projectId=" + projectId
                + ", runId=" + runId
                + ", rowEvaluationId=" + rowEvaluationId
                + ", evaluationSubjectType=" + evaluationSubjectType
                + ", evaluationSubjectId=" + evaluationSubjectId
                + ", approvalId=[REFERENCE_ONLY]"
                + ", configFingerprint=[HASH]"
                + ", itemRef=" + item.itemRef()
                + ", contentHash=" + item.contentHash()
                + ", taskVersions=" + taskVersions.size()
                + ", retentionDeadline=" + retentionDeadline
                + ", semanticCachePolicy=" + semanticCachePolicy
                + ", privateContent=[REDACTED]]";
        }
    }
}
