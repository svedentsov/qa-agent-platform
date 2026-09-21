package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelBindingMode;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorPromptContractsTest {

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
                PushEvaluatorPromptContracts.FailureAction.REVIEW,
                null,
                null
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
                PushEvaluatorPromptContracts.FailureAction.MARK_FAILED,
                null,
                null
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
                                "title",
                                PushEvaluatorPromptContracts
                                        .ApplicabilityOperator.ONE_OF,
                                 List.of("Скидка 20%", "Другой заголовок")
                        ))
                )
        );

        assertThat(conditional.requestFingerprintMaterial())
                .contains("push-evaluator-applicability-v1")
                .contains("title")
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
    void projectedReferenceMatchIsVersionedValidatedAndFingerprinted() {
        var defaults = RuntimeConfiguration.DEFAULT_LLM;
        UUID referenceVersionId = UUID.fromString(
            "20000000-0000-0000-0000-000000000010"
        );
        var projection = new PushEvaluatorPromptContracts
            .ReferenceMatchProjection(
            PushEvaluatorPromptContracts.ReferenceMatchProjection.VERSION,
            List.of("HEALTH_IMMUNITY_WORDING"),
            List.of(PushEvaluatorPromptContracts.ReferenceMatchField.VALUE)
        );
        var projectedCondition = new PushEvaluatorPromptContracts
            .ApplicabilityCondition(
            "legal_reference",
            PushEvaluatorPromptContracts.ApplicabilityOperator.MATCHED,
            List.of(),
            projection
        );
        var runtime = new RuntimeConfiguration(
            defaults.configurationVersion(),
            defaults.mechanism(),
            List.of(
                new PushEvaluatorPromptContracts.InputVariable(
                    "title",
                    PushEvaluatorPromptContracts.InputSource.TITLE,
                    true
                ),
                new PushEvaluatorPromptContracts.InputVariable(
                    "legal_reference",
                    PushEvaluatorPromptContracts.InputSource.PROJECT_REFERENCE,
                    true,
                    PushProfileCatalogContracts.ReferenceType.LEGAL_REFERENCE,
                    referenceVersionId
                )
            ),
            defaults.output(),
            defaults.failureAction(),
            new PushEvaluatorPromptContracts.ApplicabilityPolicy(
                PushEvaluatorPromptContracts.ApplicabilityPolicy
                    .PROJECTED_MATCH_VERSION,
                List.of(projectedCondition)
            )
        );

        assertThat(runtime.requestFingerprintMaterial())
            .contains("push-evaluator-applicability-v2")
            .contains("push-evaluator-reference-match-v1")
            .contains("HEALTH_IMMUNITY_WORDING")
            .contains("VALUE");
        assertThat(new PushEvaluatorPromptContracts.ApplicabilityCondition(
            "legal_reference",
            PushEvaluatorPromptContracts.ApplicabilityOperator.MATCHED,
            List.of()
        ).toString()).isEqualTo(
            "ApplicabilityCondition[inputName=legal_reference, "
                + "operator=MATCHED, values=[]]"
        );
        assertThatThrownBy(() -> new PushEvaluatorPromptContracts
            .ApplicabilityPolicy(
            PushEvaluatorPromptContracts.ApplicabilityPolicy.VERSION,
            List.of(projectedCondition)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("projection");
    }

    @Test
    void legacyAndProjectedApplicabilityPoliciesRoundTripAsStrictJson()
        throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        String legacyJson = """
            {
              "policyVersion":"push-evaluator-applicability-v1",
              "conditions":[{
                "inputName":"legal_reference",
                "operator":"PRESENT",
                "values":[]
              }]
            }
            """;
        String projectedJson = """
            {
              "policyVersion":"push-evaluator-applicability-v2",
              "conditions":[{
                "inputName":"legal_reference",
                "operator":"MATCHED",
                "values":[],
                "referenceMatchProjection":{
                  "projectionVersion":"push-evaluator-reference-match-v1",
                  "entryScope":"TERMS",
                  "eligibleEntryTerms":[" HEALTH_IMMUNITY_WORDING "],
                  "fields":["VALUE","NOTE"]
                }
              }]
            }
            """;

        var legacy = mapper.readValue(
            legacyJson,
            PushEvaluatorPromptContracts.ApplicabilityPolicy.class
        );
        var projected = mapper.readValue(
            projectedJson,
            PushEvaluatorPromptContracts.ApplicabilityPolicy.class
        );

        assertThat(legacy.conditions().getFirst()
            .referenceMatchProjection()).isNull();
        assertThat(mapper.writeValueAsString(legacy))
            .doesNotContain("referenceMatchProjection");
        assertThat(projected.conditions().getFirst()
            .referenceMatchProjection().eligibleEntryTerms())
            .containsExactly("HEALTH_IMMUNITY_WORDING");
        assertThat(mapper.readValue(
            mapper.writeValueAsString(projected),
            PushEvaluatorPromptContracts.ApplicabilityPolicy.class
        )).isEqualTo(projected);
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
                PushEvaluatorPromptContracts.FailureAction.REVIEW,
                null,
                null
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MARK_FAILED");

        assertThatThrownBy(() -> new PushEvaluatorPromptContracts.ScoreScale(
                PushEvaluatorPromptContracts.ScoreScale.LEGACY_VERSION,
                PushEvaluatorPromptContracts.ScoreDirection.HIGHER_IS_BETTER,
                null,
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
                PushEvaluatorPromptContracts.FailureAction.MARK_FAILED,
                null,
                null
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
