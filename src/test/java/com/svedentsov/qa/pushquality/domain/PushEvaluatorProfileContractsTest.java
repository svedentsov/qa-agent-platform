package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorBinding;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorProfileContracts
        .EvaluatorPromptLineage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityCondition;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityOperator;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ApplicabilityPolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ReferenceMatchField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ReferenceMatchProjection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ScoreScale;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE;
import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorProfileContractsTest {

    private static final UUID EVALUATOR_VERSION_ID = UUID.fromString(
            "20000000-0000-0000-0000-000000000001"
    );
    private static final UUID REFERENCE_VERSION_ID = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
    );

    @Test
    void promptLineageMatchesBindingsAfterJsonRoundTrip() throws Exception {
        List<EvaluatorBinding> bindings = List.of(binding(
                ReferenceType.BRAND_DICTIONARY,
                REFERENCE_VERSION_ID
        ));
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
                bindings,
                "c".repeat(64)
        );
        ObjectMapper objectMapper = new ObjectMapper()
                .findAndRegisterModules();

        List<EvaluatorBinding> restored = objectMapper.readValue(
                objectMapper.writeValueAsBytes(bindings),
                new TypeReference<List<EvaluatorBinding>>() { }
        );

        assertThat(restored).isEqualTo(bindings);
        assertThat(lineage.matchesBindings(restored)).isTrue();
    }

    @Test
    void promptLineageIncludesExactProjectReferenceTypeAndVersion() {
        List<EvaluatorBinding> bindings = List.of(binding(
                ReferenceType.BRAND_DICTIONARY,
                REFERENCE_VERSION_ID
        ));
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
                bindings,
                "c".repeat(64)
        );

        assertThat(lineage.matchesBindings(List.of(binding(
                ReferenceType.EDITORIAL_LEXICON,
                REFERENCE_VERSION_ID
        )))).isFalse();
        assertThat(lineage.matchesBindings(List.of(binding(
                ReferenceType.BRAND_DICTIONARY,
                UUID.fromString(
                        "30000000-0000-0000-0000-000000000099"
                )
        )))).isFalse();
    }

    @Test
    void promptLineageIncludesEveryNumericScoreAnchor() throws Exception {
        List<EvaluatorBinding> bindings = List.of(numericBinding(
                "Критерий выполнен полностью."
        ));
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
                bindings,
                "c".repeat(64)
        );
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        List<EvaluatorBinding> restored = objectMapper.readValue(
                objectMapper.writeValueAsBytes(bindings),
                new TypeReference<List<EvaluatorBinding>>() { }
        );

        assertThat(lineage.matchesBindings(restored)).isTrue();
        assertThat(lineage.matchesBindings(List.of(numericBinding(
                "Критерий выполнен без единого отклонения."
        )))).isFalse();
    }

    @Test
    void promptLineageIncludesExecutableApplicabilityPolicy() {
        EvaluatorBinding promo = numericBinding(
                "Критерий выполнен полностью.",
                "PROMO"
        );
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
                List.of(promo),
                "c".repeat(64)
        );

        assertThat(lineage.matchesBindings(List.of(numericBinding(
                "Критерий выполнен полностью.",
                "SERVICE"
        )))).isFalse();
    }

    @Test
    void promptLineageIncludesReferenceMatchProjection() {
        EvaluatorBinding health = projectedReferenceBinding(
            "HEALTH_CLAIM_WORDING",
            ReferenceMatchField.VALUE
        );
        EvaluatorPromptLineage lineage = EvaluatorPromptLineage.materialized(
            List.of(health),
            "c".repeat(64)
        );

        assertThat(lineage.matchesBindings(List.of(projectedReferenceBinding(
            "PRODUCT_PROPERTY_WORDING",
            ReferenceMatchField.VALUE
        )))).isFalse();
        assertThat(lineage.matchesBindings(List.of(projectedReferenceBinding(
            "HEALTH_CLAIM_WORDING",
            ReferenceMatchField.NOTE
        )))).isFalse();
    }

    private static EvaluatorBinding binding(
            ReferenceType referenceType,
            UUID referenceVersionId
    ) {
        RuntimeConfiguration execution = new RuntimeConfiguration(
                RuntimeConfiguration.VERSION,
                ExecutionMechanism.LLM,
                List.of(
                        new InputVariable(
                                "title",
                                InputSource.TITLE,
                                true
                        ),
                        new InputVariable(
                                "dictionary",
                                InputSource.PROJECT_REFERENCE,
                                true,
                                referenceType,
                                referenceVersionId
                        )
                ),
                new OutputConfiguration(
                        "configurable-evaluator-v1",
                        Set.of("REVIEW", "VIOLATION", "COMPLIANT"),
                        true
                ),
                FailureAction.MARK_FAILED,
                null,
                null
        );
        return new EvaluatorBinding(
                "TOV_PROJECT_DICTIONARY",
                "TONE_OF_VOICE",
                CONFIGURABLE_EVALUATOR_EXECUTE,
                EVALUATOR_VERSION_ID,
                4,
                "a".repeat(64),
                "evaluator-version:" + EVALUATOR_VERSION_ID + ":4",
                "b".repeat(64),
                execution
        );
    }

    private static EvaluatorBinding numericBinding(String topDescription) {
        return numericBinding(topDescription, null);
    }

    private static EvaluatorBinding projectedReferenceBinding(
        String eligibleEntryTerm,
        ReferenceMatchField field
    ) {
        RuntimeConfiguration defaults = RuntimeConfiguration.DEFAULT_LLM;
        RuntimeConfiguration execution = new RuntimeConfiguration(
            defaults.configurationVersion(),
            defaults.mechanism(),
            List.of(
                new InputVariable("title", InputSource.TITLE, true),
                new InputVariable(
                    "dictionary",
                    InputSource.PROJECT_REFERENCE,
                    true,
                    ReferenceType.LEGAL_REFERENCE,
                    REFERENCE_VERSION_ID
                )
            ),
            defaults.output(),
            defaults.failureAction(),
            new ApplicabilityPolicy(
                ApplicabilityPolicy.PROJECTED_MATCH_VERSION,
                List.of(new ApplicabilityCondition(
                    "dictionary",
                    ApplicabilityOperator.MATCHED,
                    List.of(),
                    new ReferenceMatchProjection(
                        ReferenceMatchProjection.VERSION,
                        List.of(eligibleEntryTerm),
                        List.of(field)
                    )
                ))
            )
        );
        return new EvaluatorBinding(
            "TOV_PROJECTED_REFERENCE",
            "TONE_OF_VOICE",
            CONFIGURABLE_EVALUATOR_EXECUTE,
            EVALUATOR_VERSION_ID,
            6,
            "f".repeat(64),
            "evaluator-version:" + EVALUATOR_VERSION_ID + ":6",
            "1".repeat(64),
            execution
        );
    }

    private static EvaluatorBinding numericBinding(
            String topDescription,
            String expectedTitle
    ) {
        ScoreScale scale = new ScoreScale(
                ScoreScale.LEGACY_VERSION,
                ScoreDirection.HIGHER_IS_BETTER,
                null,
                List.of(BigDecimal.ZERO, BigDecimal.ONE),
                List.of(
                        new ScoreAnchor(
                                BigDecimal.ZERO,
                                "Не соответствует",
                                "Критерий явно не выполнен."
                        ),
                        new ScoreAnchor(
                                BigDecimal.ONE,
                                "Полностью соответствует",
                                topDescription
                        )
                )
        );
        RuntimeConfiguration execution = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                List.of(new InputVariable(
                        "title",
                        InputSource.TITLE,
                        true
                )),
                new OutputConfiguration(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        true,
                        scale
                ),
                FailureAction.MARK_FAILED,
                expectedTitle == null ? null : new ApplicabilityPolicy(
                        ApplicabilityPolicy.VERSION,
                        List.of(new ApplicabilityCondition(
                                "title",
                                ApplicabilityOperator.EQUALS,
                                List.of(expectedTitle)
                        ))
                )
        );
        return new EvaluatorBinding(
                "CUSTOM_NUMERIC_QUALITY",
                "CONTENT_QUALITY",
                CONFIGURABLE_EVALUATOR_EXECUTE,
                EVALUATOR_VERSION_ID,
                5,
                "d".repeat(64),
                "evaluator-version:" + EVALUATOR_VERSION_ID + ":5",
                "e".repeat(64),
                execution
        );
    }
}
