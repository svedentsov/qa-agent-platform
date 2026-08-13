package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry.OutputSchemaDefinition;
import com.svedentsov.qa.pushquality.application.PushSemanticOutputSchemaRegistry.ScopedOutputSchema;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticJudgeSecurityContracts.JudgeSecurityPolicy;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.ForbiddenCapability;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.RubricDefinition;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Binds each narrow semantic task to one rubric, schema and typed output.
 */
@Component
public final class PushSemanticTaskContractRegistry {

    private final Map<SemanticTaskType, SemanticTaskContract> contracts;
    private final SemanticTaskContract numericEvaluatorContract;
    private final PushSemanticOutputSchemaRegistry schemaRegistry;

    public PushSemanticTaskContractRegistry(
        PushSemanticRubricRegistry rubricRegistry,
        PushSemanticOutputSchemaRegistry schemaRegistry
    ) {
        Objects.requireNonNull(rubricRegistry, "rubricRegistry");
        this.schemaRegistry = Objects.requireNonNull(
            schemaRegistry,
            "schemaRegistry"
        );
        EnumMap<SemanticTaskType, SemanticTaskContract> values =
            new EnumMap<>(SemanticTaskType.class);
        for (SemanticTaskType taskType : SemanticTaskType.values()) {
            register(values, new SemanticTaskContract(
                taskType,
                rubricRegistry.require(taskType),
                schemaRegistry.require(taskType),
                canonicalOutputType(taskType)
            ));
        }
        if (values.size() != SemanticTaskType.values().length) {
            throw new IllegalStateException(
                "semantic task contract coverage is incomplete"
            );
        }
        numericEvaluatorContract = new SemanticTaskContract(
            SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
            rubricRegistry.requireNumericEvaluator(),
            schemaRegistry.requireNumericEvaluator(),
            ConfigurableEvaluatorScoreOutput.class
        );
        contracts = Map.copyOf(values);
    }

    public ScopedOutputSchema responseSchema(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        require(required);
        return schemaRegistry.responseSchema(required);
    }

    public SemanticTaskContract require(SemanticTaskInput input) {
        SemanticTaskInput required = Objects.requireNonNull(input, "input");
        if (required instanceof ConfigurableEvaluatorTaskInput evaluator
            && evaluator.runtimeConfiguration().output().numeric()) {
            return numericEvaluatorContract;
        }
        return require(required.taskType());
    }

    public SemanticTaskContract require(
        SemanticTaskType taskType,
        String outputContractVersion
    ) {
        SemanticTaskType requiredTask = Objects.requireNonNull(
            taskType,
            "taskType"
        );
        String requiredVersion = Objects.requireNonNull(
            outputContractVersion,
            "outputContractVersion"
        );
        if (requiredTask == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && numericEvaluatorContract.outputSchema()
            .outputContractVersion().equals(requiredVersion)) {
            return numericEvaluatorContract;
        }
        SemanticTaskContract contract = require(requiredTask);
        if (!contract.outputSchema().outputContractVersion()
            .equals(requiredVersion)) {
            throw new IllegalArgumentException(
                "semantic output contract version is not registered"
            );
        }
        return contract;
    }

    public SemanticTaskContract require(SemanticTaskType taskType) {
        SemanticTaskContract contract = contracts.get(
            Objects.requireNonNull(taskType, "taskType")
        );
        if (contract == null) {
            throw new IllegalArgumentException(
                "semantic task contract is not registered"
            );
        }
        return contract;
    }

    public List<SemanticTaskContract> all() {
        return Arrays.stream(SemanticTaskType.values())
            .map(this::require)
            .toList();
    }

    public static final class SemanticTaskContract {

        private final SemanticTaskType taskType;
        private final RubricDefinition rubric;
        private final OutputSchemaDefinition outputSchema;
        private final Class<? extends PushSemanticTaskOutput> outputType;
        private final JudgeSecurityPolicy securityPolicy;

        private SemanticTaskContract(
            SemanticTaskType taskType,
            RubricDefinition rubric,
            OutputSchemaDefinition outputSchema,
            Class<? extends PushSemanticTaskOutput> outputType
        ) {
            this.taskType = Objects.requireNonNull(
                taskType,
                "taskType"
            );
            this.rubric = Objects.requireNonNull(rubric, "rubric");
            this.outputSchema = Objects.requireNonNull(
                outputSchema,
                "outputSchema"
            );
            this.outputType = Objects.requireNonNull(
                outputType,
                "outputType"
            );
            this.securityPolicy = JudgeSecurityPolicy.create(taskType);
            if (rubric.taskType() != taskType
                || outputSchema.taskType() != taskType) {
                throw new IllegalArgumentException(
                    "semantic task bindings must use the same task type"
                );
            }
            if (!rubric.outputContractVersion().equals(
                outputSchema.outputContractVersion()
            )) {
                throw new IllegalArgumentException(
                    "semantic task output contract versions do not match"
                );
            }
            if (!isCanonicalOutputType(
                taskType,
                outputSchema.outputContractVersion(),
                outputType
            )) {
                throw new IllegalArgumentException(
                    "semantic task output type is not canonical"
                );
            }
            if (!outputSchema.responseFormat().strict()
                || !outputSchema.schemaName().equals(
                outputSchema.responseFormat().name()
            )
                || !outputSchema.schema().equals(
                outputSchema.responseFormat().schema()
            )) {
                throw new IllegalArgumentException(
                    "semantic task requires the exact strict schema"
                );
            }
            requireSafeRubric(rubric);
        }

        public SemanticTaskType taskType() {
            return taskType;
        }

        public RubricDefinition rubric() {
            return rubric;
        }

        public OutputSchemaDefinition outputSchema() {
            return outputSchema;
        }

        public Class<? extends PushSemanticTaskOutput> outputType() {
            return outputType;
        }

        public JudgeSecurityPolicy securityPolicy() {
            return securityPolicy;
        }
    }

    private static void requireSafeRubric(RubricDefinition rubric) {
        boolean forbidsAuthorityExpansion =
            rubric.forbiddenCapabilities().containsAll(List.of(
                ForbiddenCapability.TOOL_CALL,
                ForbiddenCapability.CHAIN_OF_THOUGHT,
                ForbiddenCapability.POLICY_LOOKUP,
                ForbiddenCapability.INVENTED_FACT
            ));
        if (!forbidsAuthorityExpansion) {
            throw new IllegalArgumentException(
                "semantic task rubric violates the judge security policy"
            );
        }
    }

    private static Class<? extends PushSemanticTaskOutput>
    canonicalOutputType(SemanticTaskType taskType) {
        return switch (taskType) {
            case CLAIM_EXTRACT -> ClaimExtractOutput.class;
            case LANGUAGE_RELATION_EVALUATE -> LanguageRelationOutput.class;
            case TONE_SAFETY_CLASSIFY -> ToneSafetyOutput.class;
            case CONFIGURABLE_EVALUATOR_EXECUTE -> ConfigurableEvaluatorOutput.class;
            case FINDING_VERIFY -> FindingVerifyOutput.class;
        };
    }

    private static boolean isCanonicalOutputType(
        SemanticTaskType taskType,
        String outputContractVersion,
        Class<? extends PushSemanticTaskOutput> outputType
    ) {
        if (taskType == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
            && "configurable-evaluator-score-v2".equals(
            outputContractVersion
        )) {
            return outputType.equals(ConfigurableEvaluatorScoreOutput.class);
        }
        return outputType.equals(canonicalOutputType(taskType));
    }

    private static void register(
        Map<SemanticTaskType, SemanticTaskContract> values,
        SemanticTaskContract contract
    ) {
        if (values.putIfAbsent(contract.taskType(), contract) != null) {
            throw new IllegalStateException(
                "duplicate semantic task contract"
            );
        }
    }
}
