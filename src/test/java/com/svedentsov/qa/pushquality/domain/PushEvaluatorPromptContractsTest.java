package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptCompiler;
import com.svedentsov.qa.pushquality.application
        .PushEvaluatorPromptLintValidator;
import com.svedentsov.qa.pushquality.application
        .PushSemanticOutputSchemaRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticRubricRegistry;
import com.svedentsov.qa.pushquality.application
        .PushSemanticTaskContractRegistry;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .EvaluatorPromptVersionHistory;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .EvaluatorPromptVersionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .EvaluatorPromptVersionView;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .PromptVersionLabel;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptQualityState;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .CONTRACT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorPromptContractsTest {

    private static final String FAMILY_CODE = "BRAND_LANGUAGE";
    private final PushSemanticTaskContractRegistry contracts =
            new PushSemanticTaskContractRegistry(
                    new PushSemanticRubricRegistry(),
                    new PushSemanticOutputSchemaRegistry()
            );
    private final PushEvaluatorPromptCompiler compiler =
            new PushEvaluatorPromptCompiler(
                    new PushEvaluatorPromptLintValidator(),
                    contracts
            );

    @Test
    void evaluatorVersionOwnsPromptAndHasDefinitionScopedEtag() {
        UUID versionId = UUID.randomUUID();
        String promptTemplate = "Проверь {{title}} по видимому правилу.";
        byte[] encoded = compiler.encode(promptTemplate);
        var view = new EvaluatorPromptVersionView(
                CONTRACT_VERSION,
                UUID.randomUUID(),
                "TOV_FRIENDLY_TONE",
                FAMILY_CODE,
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE,
                3,
                versionId,
                1,
                null,
                null,
                promptTemplate,
                compiler.digest(encoded),
                PromptQualityState.NEEDS_CHECK,
                compiler.lint(promptTemplate),
                compiler.protection(),
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "push-semantic-model-binding-v1"
                ),
                ModelConfiguration.DEFAULT,
                RuntimeConfiguration.DEFAULT_LLM,
                Set.of(
                        PromptVersionLabel.LATEST,
                        PromptVersionLabel.PRODUCTION
                ),
                true,
                "platform",
                Instant.parse("2026-08-05T00:00:00Z")
        );

        assertThat(view.evaluatorCode()).isEqualTo("TOV_FRIENDLY_TONE");
        assertThat(view.promptTemplate()).doesNotContain(
                "System prompt",
                "User prompt"
        );
        assertThat(view.etag())
                .isEqualTo("\"push-evaluator-TOV_FRIENDLY_TONE-3\"");
        assertThat(view.runtimeConfiguration())
                .isEqualTo(RuntimeConfiguration.DEFAULT_LLM);
    }

    @Test
    void runtimeConfigurationIsFamilyAgnosticAndContainsNoHiddenPrompt() {
        var configuration = new RuntimeConfiguration(
                RuntimeConfiguration.VERSION,
                PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                List.of(new PushEvaluatorPromptContracts.InputVariable(
                        "message",
                        PushEvaluatorPromptContracts.InputSource.DESCRIPTION,
                        true
                )),
                new PushEvaluatorPromptContracts.OutputConfiguration(
                        "configurable-evaluator-v1",
                        java.util.Set.of("COMPLIANT", "VIOLATION", "REVIEW"),
                        true
                ),
                PushEvaluatorPromptContracts.FailureAction.REVIEW
        );

        assertThat(configuration.inputSources())
                .containsEntry(
                        "message",
                        PushEvaluatorPromptContracts.InputSource.DESCRIPTION
                );
        assertThat(configuration.toString())
                .doesNotContain("promptTemplate", "systemPrompt", "userPrompt");
    }

    @Test
    void numericRuntimeOwnsAContinuousAnchoredScaleWithoutOutcomes() {
        var scale = numericScale();
        var configuration = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new PushEvaluatorPromptContracts.OutputConfiguration(
                        PushEvaluatorPromptContracts.OutputConfiguration
                                .NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        scale
                ),
                PushEvaluatorPromptContracts.FailureAction.MARK_FAILED
        );

        assertThat(configuration.output().numeric()).isTrue();
        assertThat(configuration.output().allowedOutcomes()).isEmpty();
        assertThat(configuration.output().scoreScale().allowedValues())
                .isEmpty();
        assertThat(scale.permits(new BigDecimal("0.5000"))).isTrue();
        assertThat(scale.permits(new BigDecimal("0.2734"))).isTrue();
    }

    @Test
    void binaryRuntimePermitsOnlyTheTwoEndpoints() {
        var scale = new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.CURRENT_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                PushEvaluatorPromptContracts.ScoreScaleMode.BINARY,
                List.of(BigDecimal.ZERO, BigDecimal.ONE),
                List.of(
                        anchor("0", "Не соответствует"),
                        anchor("1", "Соответствует")
                )
        );

        assertThat(scale.permits(BigDecimal.ZERO)).isTrue();
        assertThat(scale.permits(BigDecimal.ONE)).isTrue();
        assertThat(scale.permits(new BigDecimal("0.5"))).isFalse();
    }

    @Test
    void numericRuntimeFingerprintIncludesEveryReviewedAnchor() {
        RuntimeConfiguration baseline = numericRuntime(numericScale());
        var changedScale = new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.CURRENT_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                PushEvaluatorPromptContracts.ScoreScaleMode.CONTINUOUS,
                List.of(),
                List.of(
                        anchor("0", "Не соответствует"),
                        anchor("0.5", "Пограничное соответствие"),
                        anchor("1", "Соответствует")
                )
        );

        assertThat(baseline.requestFingerprintMaterial())
                .isNotEqualTo(numericRuntime(changedScale)
                        .requestFingerprintMaterial())
                .contains("push-evaluator-score-scale-v2")
                .contains("CONTINUOUS");
    }

    @Test
    void runtimeOwnsValidatedApplicabilityAndIncludesItInIdentity() {
        RuntimeConfiguration baseline = numericRuntime(numericScale());
        RuntimeConfiguration conditional = new RuntimeConfiguration(
                baseline.configurationVersion(),
                baseline.mechanism(),
                baseline.inputs(),
                baseline.output(),
                baseline.failureAction(),
                new PushEvaluatorPromptContracts.ApplicabilityPolicy(
                        PushEvaluatorPromptContracts.ApplicabilityPolicy
                                .VERSION,
                        List.of(new PushEvaluatorPromptContracts
                                .ApplicabilityCondition(
                                "campaign_type",
                                PushEvaluatorPromptContracts
                                        .ApplicabilityOperator.ONE_OF,
                                List.of("PROMO", "SERVICE")
                        ))
                )
        );

        assertThat(conditional.requestFingerprintMaterial())
                .contains("push-evaluator-applicability-v1")
                .contains("campaign_type")
                .contains("ONE_OF")
                .isNotEqualTo(baseline.requestFingerprintMaterial());

        assertThatThrownBy(() -> new RuntimeConfiguration(
                baseline.configurationVersion(),
                baseline.mechanism(),
                baseline.inputs(),
                baseline.output(),
                baseline.failureAction(),
                new PushEvaluatorPromptContracts.ApplicabilityPolicy(
                        PushEvaluatorPromptContracts.ApplicabilityPolicy
                                .VERSION,
                        List.of(new PushEvaluatorPromptContracts
                                .ApplicabilityCondition(
                                "missing_input",
                                PushEvaluatorPromptContracts
                                        .ApplicabilityOperator.PRESENT,
                                List.of()
                        ))
                )
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown input");
    }

    @Test
    void numericRuntimeRejectsCategoricalFallbackAndUnanchoredPrecision() {
        assertThatThrownBy(() -> new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new PushEvaluatorPromptContracts.OutputConfiguration(
                        PushEvaluatorPromptContracts.OutputConfiguration
                                .NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        numericScale()
                ),
                PushEvaluatorPromptContracts.FailureAction.REVIEW
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MARK_FAILED");

        assertThatThrownBy(() -> new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                List.of(
                        BigDecimal.ZERO,
                        new BigDecimal("0.33333"),
                        BigDecimal.ONE
                ),
                List.of(
                        anchor("0", "Низко"),
                        anchor("0.33333", "Средне"),
                        anchor("1", "Высоко")
                )
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("four fractional digits");
    }

    @Test
    void historyRequiresExactlyOneCurrentVersion() {
        var summary = new EvaluatorPromptVersionSummary(
                UUID.randomUUID(),
                1,
                null,
                "a".repeat(64),
                PromptQualityState.NEEDS_CHECK,
                new ModelBinding(
                        ModelBindingMode.PROJECT_DEFAULT,
                        null,
                        "push-semantic-model-binding-v1"
                ),
                false,
                "platform",
                Instant.parse("2026-08-05T00:00:00Z")
        );

        assertThatThrownBy(() -> new EvaluatorPromptVersionHistory(
                CONTRACT_VERSION,
                UUID.randomUUID(),
                "TOV_FRIENDLY_TONE",
                1,
                List.of(summary)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("one current version");
    }

    @Test
    void projectDefaultModelCannotHideAPin() {
        assertThatThrownBy(() -> new ModelBinding(
                ModelBindingMode.PROJECT_DEFAULT,
                "hidden-model",
                "push-semantic-model-binding-v1"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cannot pin");
    }

    private static PushEvaluatorPromptContracts.ScoreScale numericScale() {
        return new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.CURRENT_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                PushEvaluatorPromptContracts.ScoreScaleMode.CONTINUOUS,
                List.of(),
                List.of(
                        anchor("0", "Не соответствует"),
                        anchor("0.5", "Частично соответствует"),
                        anchor("1", "Соответствует")
                )
        );
    }

    private static RuntimeConfiguration numericRuntime(
            PushEvaluatorPromptContracts.ScoreScale scale
    ) {
        return new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                PushEvaluatorPromptContracts.ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new PushEvaluatorPromptContracts.OutputConfiguration(
                        PushEvaluatorPromptContracts.OutputConfiguration
                                .NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        scale
                ),
                PushEvaluatorPromptContracts.FailureAction.MARK_FAILED
        );
    }

    private static PushEvaluatorPromptContracts.ScoreAnchor anchor(
            String value,
            String label
    ) {
        return new PushEvaluatorPromptContracts.ScoreAnchor(
                new BigDecimal(value),
                label,
                "Наблюдаемое определение уровня: " + label
        );
    }
}
