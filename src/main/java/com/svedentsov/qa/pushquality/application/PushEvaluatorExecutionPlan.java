package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Exact, ordered evaluator bindings stored in a profile publication.
 * Evaluators are independent calls; there are no implicit dependencies or
 * server-defined execution phases.
 */
public record PushEvaluatorExecutionPlan(
        List<String> evaluatorCodes,
        List<SemanticTaskType> taskTypes,
        String digest
) {

    public static final String VERSION =
            "push-evaluator-execution-plan-configurable-v1";

    public PushEvaluatorExecutionPlan {
        evaluatorCodes = List.copyOf(evaluatorCodes);
        taskTypes = List.copyOf(taskTypes);
        if (evaluatorCodes.isEmpty()
                || evaluatorCodes.size() != taskTypes.size()
                || Set.copyOf(evaluatorCodes).size() != evaluatorCodes.size()) {
            throw new IllegalArgumentException(
                    "Evaluator execution plan is invalid"
            );
        }
        if (taskTypes.stream().anyMatch(taskType -> taskType
                != SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE)) {
            throw new IllegalArgumentException(
                    "Only configurable evaluator bindings may be executed"
            );
        }
        if (!Objects.requireNonNull(digest, "digest").equals(
                digest(evaluatorCodes, taskTypes)
        )) {
            throw new IllegalArgumentException(
                    "Evaluator execution plan digest mismatch"
            );
        }
    }

    /** Preserves the exact order pinned by the immutable publication. */
    public static PushEvaluatorExecutionPlan compileBindings(
            Collection<EvaluatorBinding> bindings
    ) {
        List<EvaluatorBinding> values = List.copyOf(Objects.requireNonNull(
                bindings,
                "bindings"
        ));
        if (values.isEmpty()) {
            throw new IllegalArgumentException(
                    "At least one evaluator is required"
            );
        }
        List<String> evaluatorCodes = values.stream()
                .map(EvaluatorBinding::evaluatorCode)
                .toList();
        List<SemanticTaskType> taskTypes = values.stream()
                .map(EvaluatorBinding::taskType)
                .toList();
        return new PushEvaluatorExecutionPlan(
                evaluatorCodes,
                taskTypes,
                digest(evaluatorCodes, taskTypes)
        );
    }

    private static String digest(
            List<String> evaluatorCodes,
            List<SemanticTaskType> taskTypes
    ) {
        try {
            StringBuilder value = new StringBuilder(VERSION);
            for (int index = 0; index < evaluatorCodes.size(); index++) {
                value.append('\n').append(evaluatorCodes.get(index))
                        .append(':').append(taskTypes.get(index).name());
            }
            return HexFormat.of().formatHex(MessageDigest
                    .getInstance("SHA-256")
                    .digest(value.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not digest evaluator plan",
                    error
            );
        }
    }
}
