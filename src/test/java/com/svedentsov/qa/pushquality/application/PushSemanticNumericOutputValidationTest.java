package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticNumericOutputValidationTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000011"
    );
    private static final UUID RUN_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000012"
    );
    private static final String HASH = "a".repeat(64);
    private static final EvaluatorRuleGroup FAMILY =
        EvaluatorRuleGroup.valueOf("STYLE");
    private static final EvaluatorRuleCode CODE =
        EvaluatorRuleCode.of("QUALITY_FRIENDLY", FAMILY);

    private final PushSemanticTaskContractRegistry contracts =
        new PushSemanticTaskContractRegistry(
            new PushSemanticRubricRegistry(),
            new PushSemanticOutputSchemaRegistry()
        );
    private final PushSemanticOutputValidator outputValidator =
        new PushSemanticOutputValidator();
    private final PushEvidenceGroundingValidator groundingValidator =
        new PushEvidenceGroundingValidator();

    @Test
    void acceptsAllowedScoreAndGroundsTheRequestedQuoteOccurrence() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            new BigDecimal("0.5"),
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                2
            )
        );

        var grounded = groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        );

        assertThat(grounded.validated().output()).isSameAs(output);
    }

    @Test
    void rejectsScoreOutsideTheImmutableEvaluatorScale() {
        ConfigurableEvaluatorTaskInput input = input();

        assertThatThrownBy(() -> outputValidator.validate(
            access(input),
            input,
            numericOutput(new BigDecimal("0.6"), null)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact task/reference");
    }

    @Test
    void rejectsAQuoteOccurrenceThatDoesNotExist() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorScoreOutput output = numericOutput(
            BigDecimal.ONE,
            new EvaluatorScoreEvidence(
                SemanticContentField.TITLE,
                "Bad",
                3
            )
        );

        assertThatThrownBy(() -> groundingValidator.validate(
            outputValidator.validate(access(input), input, output)
        )).isInstanceOfSatisfying(
            PushEvidenceGroundingValidator.GroundingRejectedException.class,
            failure -> assertThat(failure.violation()).isEqualTo(
                PushEvidenceGroundingValidator.GroundingViolation
                    .QUOTE_OCCURRENCE_MISSING
            )
        );
    }

    @Test
    void acceptsEmptyEvidenceForPerfectScoreWhenEvidenceIsRequired() {
        ConfigurableEvaluatorTaskInput input = input(true);

        assertThat(outputValidator.validate(
            access(input),
            input,
            numericOutput(BigDecimal.ONE, null)
        ).output()).isInstanceOf(ConfigurableEvaluatorScoreOutput.class);
    }

    @Test
    void rejectsEmptyEvidenceForNonPerfectScoreWhenEvidenceIsRequired() {
        ConfigurableEvaluatorTaskInput input = input(true);

        assertThatThrownBy(() -> outputValidator.validate(
            access(input),
            input,
            numericOutput(new BigDecimal("0.5"), null)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("exact task/reference");
    }

    @Test
    void rejectsCategoricalOutputForANumericRuntime() {
        ConfigurableEvaluatorTaskInput input = input();
        ConfigurableEvaluatorOutput categorical =
            new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                FAMILY,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorResult(
                    "evaluator:item-1",
                    HASH,
                    CODE,
                    EvaluatorOutcome.COMPLIANT,
                    EvaluatorReasonCode.RULE_COMPLIANT,
                    null,
                    null,
                    null
                ))
            );

        assertThatThrownBy(() -> outputValidator.validate(
            access(input), input, categorical
        )).isInstanceOf(IllegalArgumentException.class);
    }

    private PushSemanticBatchAccess access(
        ConfigurableEvaluatorTaskInput input
    ) {
        var contract = contracts.require(input.taskType());
        var scopedSchema = contracts.responseSchema(input);
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
            "push-content-v1",
            contract.rubric().promptVersion(),
            "1".repeat(64),
            contract.rubric().rubricVersion(),
            contract.rubric().rubricDigest(),
            input.runtimeConfiguration().output().schemaVersion(),
            scopedSchema.schemaDigest(),
            "gpt-oss-20b-local-v1",
            "2".repeat(64),
            PushSemanticBatchSanitizer.VERSION,
            "content-only-v1"
        );
        return new PushSemanticBatchAccess(
            PROJECT_ID,
            RUN_ID,
            EvaluationSubjectType.BATCH_RUN,
            RUN_ID,
            UUID.fromString("30000000-0000-0000-0000-000000000013"),
            UUID.fromString("40000000-0000-0000-0000-000000000014"),
            input.taskType(),
            "3".repeat(64),
            PushSemanticTaskInputFingerprint.digest(input),
            versions,
            Instant.parse("2027-01-01T00:00:00Z"),
            List.of(new ExpectedReference(
                "evaluator:item-1", HASH, null
            ))
        );
    }

    private static ConfigurableEvaluatorTaskInput input() {
        return input(false);
    }

    private static ConfigurableEvaluatorTaskInput input(
        boolean evidenceRequired
    ) {
        SemanticContentItem content = new SemanticContentItem(
            "content-1",
            HASH,
            "ru-RU",
            "PROMO",
            "platform-v1",
            "Bad title Bad",
            "Description",
            List.of()
        );
        return new ConfigurableEvaluatorTaskInput(
            FAMILY,
            "evaluator-version:test:score-v2",
            List.of(new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                HASH,
                CODE,
                content,
                List.of(new EvidenceSpan(
                    SemanticContentField.TITLE,
                    0,
                    3,
                    "Bad"
                ))
            )),
            "b".repeat(64),
            runtime(evidenceRequired)
        );
    }

    private static RuntimeConfiguration runtime(boolean evidenceRequired) {
        List<BigDecimal> values = List.of(
            BigDecimal.ZERO,
            new BigDecimal("0.5"),
            BigDecimal.ONE
        );
        ScoreScale scale = new ScoreScale(
            ScoreScale.VERSION,
            ScoreDirection.HIGHER_IS_BETTER,
            values,
            List.of(
                new ScoreAnchor(values.get(0), "Low", "Criterion is not met"),
                new ScoreAnchor(values.get(1), "Middle", "Criterion is partly met"),
                new ScoreAnchor(values.get(2), "High", "Criterion is fully met")
            )
        );
        return new RuntimeConfiguration(
            RuntimeConfiguration.NUMERIC_VERSION,
            ExecutionMechanism.LLM,
            RuntimeConfiguration.DEFAULT_LLM.inputs(),
            new OutputConfiguration(
                OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                Set.of(),
                evidenceRequired,
                scale
            ),
            FailureAction.MARK_FAILED
        );
    }

    private static ConfigurableEvaluatorScoreOutput numericOutput(
        BigDecimal score,
        EvaluatorScoreEvidence evidence
    ) {
        return new ConfigurableEvaluatorScoreOutput(
            OutputConfiguration.NUMERIC_SCHEMA_VERSION,
            FAMILY,
            "evaluator-version:test:score-v2",
            List.of(new ConfigurableEvaluatorScoreResult(
                "evaluator:item-1",
                HASH,
                CODE,
                score,
                "A bounded explanation of the numeric score.",
                evidence == null ? List.of() : List.of(evidence)
            ))
        );
    }
}
