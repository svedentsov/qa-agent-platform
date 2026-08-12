package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class PushPackagedEvaluatorRegistryTest {

    @Test
    void registersEveryKnownMandatoryAndReferenceCheckAsNonConfigurable() {
        var system = PushPackagedEvaluatorRegistry.systemDefinitions();

        assertThat(system).hasSize(27);
        assertThat(system).extracting(
                PushPackagedEvaluatorRegistry.SystemDefinition::evaluatorCode
        ).contains(
                "UNRESOLVED_PLACEHOLDER",
                "PII_CONFIRMED",
                "EXACT_CONTENT_DUPLICATE",
                "PROMOTION_DISCOUNT_MISMATCH",
                "DELIVERY_SLA_QUALIFIER_MISSING"
        ).doesNotHaveDuplicates();
        assertThat(system).allSatisfy(definition -> {
            assertThat(definition.label())
                .containsPattern("[А-Яа-яЁё]");
            assertThat(definition.description())
                .containsPattern("[А-Яа-яЁё]");
            assertThat(definition.definitionDigest()).matches("[0-9a-f]{64}");
            assertThat(PushPackagedEvaluatorRegistry.findSystem(
                    definition.evaluatorCode()
            )).contains(definition);
        });
    }

    @Test
    void keepsEveryEmittedSystemFindingInBijectionWithTheCatalog() {
        Set<String> emitted = Set.of(
                PushUnresolvedPlaceholderRule.CODE,
                PushUnicodeIntegrityRule.CODE,
                PushProviderHardLimitRule.CODE,
                PushProviderSafeZoneRule.CODE,
                PushRecipientIdLeakageRule.CODE,
                PushConfirmedPiiRule.CODE,
                PushPiiCandidateRule.CODE,
                PushSecretExposureRule.CODE,
                PushDeterministicEvaluationService.EXACT_DUPLICATE_RULE,
                PushDeterministicEvaluationService.DUPLICATE_RECIPIENT_RULE
        );
        Set<String> expected = new java.util.HashSet<>(emitted);
        expected.addAll(PushReferenceEvaluationEngine.EVALUATOR_CODES);

        assertThat(PushPackagedEvaluatorRegistry.systemDefinitions())
                .extracting(
                        PushPackagedEvaluatorRegistry.SystemDefinition::evaluatorCode
                )
                .containsExactlyInAnyOrderElementsOf(expected);
    }
}
