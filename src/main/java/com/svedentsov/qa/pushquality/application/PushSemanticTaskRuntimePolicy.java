package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;

import java.util.Objects;

/** One pinned generation/runtime policy shared by planning, execution and lineage. */
public final class PushSemanticTaskRuntimePolicy {

    public static final String VERSION = "push-semantic-task-runtime-v5";
    public static final String PINNED_MODEL = "gpt-oss:20b";
    public static final int DEFAULT_CONTEXT_TOKENS = 8_192;
    public static final int CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS = 24_576;
    public static final int PROVIDER_TIMEOUT_MILLIS = 90_000;
    public static final String PROVIDER_TIMEOUT_ISO = "PT1M30S";
    public static final int SEED = 424_242;

    private PushSemanticTaskRuntimePolicy() {
    }

    public static int outputTokens(SemanticTaskType taskType) {
        return switch (Objects.requireNonNull(taskType, "taskType")) {
            case CLAIM_EXTRACT -> 768;
            case LANGUAGE_RELATION_EVALUATE -> 2_048;
            case CONFIGURABLE_EVALUATOR_EXECUTE -> 6_144;
            case TONE_SAFETY_CLASSIFY, FINDING_VERIFY -> 1_024;
            case REMEDIATION_PLAN -> 512;
        };
    }

    public static int contextTokens(SemanticTaskType taskType) {
        return Objects.requireNonNull(taskType, "taskType")
                == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                ? CONFIGURABLE_EVALUATOR_CONTEXT_TOKENS
                : DEFAULT_CONTEXT_TOKENS;
    }

    public static OllamaRuntimeOptions runtimeOptions(
            SemanticTaskType taskType
    ) {
        SemanticTaskType requiredTaskType = Objects.requireNonNull(
                taskType,
                "taskType"
        );
        return new OllamaRuntimeOptions(
                0.0d,
                SEED,
                contextTokens(requiredTaskType),
                1.0d,
                1,
                0.0d,
                1.0d,
                requiredTaskType
                        == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                        ? OllamaRuntimeOptions.ReasoningLevel.MEDIUM
                        : OllamaRuntimeOptions.ReasoningLevel.LOW
        );
    }

    public static int outputTokens(
            SemanticTaskType taskType,
            ModelConfiguration configuration
    ) {
        Objects.requireNonNull(taskType, "taskType");
        return configuration == null
                ? outputTokens(taskType)
                : configuration.maxOutputTokens();
    }

    public static OllamaRuntimeOptions runtimeOptions(
            SemanticTaskType taskType,
            ModelConfiguration configuration
    ) {
        OllamaRuntimeOptions defaults = runtimeOptions(taskType);
        if (configuration == null) {
            return defaults;
        }
        return new OllamaRuntimeOptions(
                configuration.temperature().doubleValue(),
                defaults.seed(),
                defaults.numContextTokens(),
                defaults.topP(),
                defaults.topK(),
                defaults.minP(),
                defaults.repeatPenalty(),
                defaults.reasoningLevel()
        );
    }

}
