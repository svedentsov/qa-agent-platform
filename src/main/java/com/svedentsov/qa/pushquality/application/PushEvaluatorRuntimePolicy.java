package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;

/**
 * Write-time policy for evaluators that must reach the model for every row
 * with their required source inputs available.
 *
 * <p>Historical versions remain readable. New versions and new profile
 * publications cannot add a pre-LLM applicability filter that silently turns
 * results into NOT_CALLED/NOT_APPLICABLE. The former campaign-context checks
 * additionally keep their observable text-only input contract.</p>
 */
final class PushEvaluatorRuntimePolicy {

    private static final Set<String> ALWAYS_CALLED_LLM_EVALUATORS = Set.of(
        "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
        "TOV_DARKSTORE_TERMINOLOGY",
        "TOV_POSITIONING_CLAIM",
        "TOV_PRODUCT_PROPERTY_GROUNDING",
        "TOV_PRODUCT_SCENARIO_FIT",
        "TOV_SITUATIONAL_FACT_GROUNDING"
    );

    private static final Set<String> TEXT_ONLY_LLM_EVALUATORS = Set.of(
        "TOV_AUDIENCE_ASSUMPTION_GROUNDING",
        "TOV_DARKSTORE_TERMINOLOGY",
        "TOV_POSITIONING_CLAIM",
        "TOV_SITUATIONAL_FACT_GROUNDING"
    );

    private PushEvaluatorRuntimePolicy() {
    }

    static void requirePublishable(
        String evaluatorCode,
        RuntimeConfiguration runtimeConfiguration
    ) {
        String code = Objects.requireNonNull(
            evaluatorCode,
            "evaluatorCode"
        );
        RuntimeConfiguration runtime = Objects.requireNonNull(
            runtimeConfiguration,
            "runtimeConfiguration"
        );
        if (!ALWAYS_CALLED_LLM_EVALUATORS.contains(code)) {
            return;
        }
        if (runtime.mechanism() != ExecutionMechanism.LLM) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATOR_LLM_EXECUTION_REQUIRED"
            );
        }
        if (runtime.applicabilityPolicy() != null) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATOR_PRE_LLM_APPLICABILITY_RETIRED"
            );
        }
        if (!TEXT_ONLY_LLM_EVALUATORS.contains(code)) {
            return;
        }
        if (runtime.inputs().stream().anyMatch(input ->
            input.source() == InputSource.CAMPAIGN_CONTEXT)) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATOR_CAMPAIGN_CONTEXT_RETIRED"
            );
        }
        Set<InputSource> inputSources = runtime.inputs().stream()
            .map(input -> input.source())
            .collect(Collectors.toUnmodifiableSet());
        if (runtime.inputs().size() != 2
            || !inputSources.equals(Set.of(
                InputSource.TITLE,
                InputSource.DESCRIPTION
            ))
            || runtime.inputs().stream().anyMatch(input -> !input.required())) {
            throw new PushQualityFailure(
                UNPROCESSABLE_ENTITY,
                "PUSH_EVALUATOR_TEXT_INPUTS_REQUIRED"
            );
        }
    }
}
