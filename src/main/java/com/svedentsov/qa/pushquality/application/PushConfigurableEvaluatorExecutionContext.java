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

    static PlanningContext planningContext(EvaluationCommand command) {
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
            required.executionPlan()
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
            || !command.taskVersions().get(call.taskType())
            .equals(call.batchCommand().versions())) {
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
        Publication evaluatorPublication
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
        }

        /**
         * Compatibility constructor for tests and historical callers that do
         * not enable shared calls. Production execution supplies the exact
         * immutable publication through the canonical constructor.
         */
        public EvaluationCommand(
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
            PushEvaluatorExecutionPlan evaluatorPlan
        ) {
            this(
                projectId,
                runId,
                rowEvaluationId,
                approvalId,
                configFingerprint,
                item,
                taskVersions,
                retentionDeadline,
                semanticCachePolicy,
                evaluationSubjectType,
                evaluationSubjectId,
                evaluatorPlan,
                null
            );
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
