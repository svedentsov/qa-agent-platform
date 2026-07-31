package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ContentField;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleEvidence;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.RuleFinding;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.ImprovementPlanStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.Remediation;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationSource;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationValidationStatus;
import com.svedentsov.qa.pushquality.domain.PushStableIds;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .REMEDIATION_VERSION;

class PushImprovementPlanAssemblerTest {

    private static final UUID EVALUATION_ID = UUID.fromString(
            "445384bb-9a25-4b44-af1a-9bb0a572158f"
    );

    private final PushImprovementPlanAssembler assembler =
            new PushImprovementPlanAssembler(
                    new PushRemediationDefinitionRegistry()
            );

    @Test
    void ordersByHardGateSeverityAndStableIdAndDeduplicatesActions() {
        RuleFinding grammar = finding(
                "GRAMMAR",
                Severity.LOW,
                false,
                "FIX_LANGUAGE_OR_GRAMMAR"
        );
        RuleFinding hardLimit = finding(
                "LIMIT",
                Severity.CRITICAL,
                true,
                "SHORTEN_TO_PROVIDER_LIMIT"
        );
        RuleFinding duplicateGrammar = finding(
                "GRAMMAR_2",
                Severity.LOW,
                false,
                "FIX_LANGUAGE_OR_GRAMMAR"
        );
        List<RuleFinding> input = List.of(
                grammar,
                hardLimit,
                duplicateGrammar
        );

        var result = assembler.assemble(
                EVALUATION_ID,
                input,
                Locale.forLanguageTag("ru")
        );

        assertThat(result.improvementPlan().status())
                .isEqualTo(ImprovementPlanStatus.AVAILABLE);
        assertThat(result.improvementPlan().generatedRewriteAvailable())
                .isFalse();
        assertThat(result.improvementPlan().orderedFindingIds())
                .containsExactly(
                        findingId(1, hardLimit),
                        java.util.stream.Stream.of(
                                        findingId(0, grammar),
                                        findingId(2, duplicateGrammar)
                                )
                                .min(java.util.Comparator.comparing(
                                        UUID::toString
                                ))
                                .orElseThrow()
                );
        assertThat(result.improvementPlan().summary())
                .startsWith("Сначала: ")
                .contains("лимита провайдера")
                .contains("грамматическую");
        assertThat(input)
                .extracting(RuleFinding::remediationActionCode)
                .containsExactly(
                        "FIX_LANGUAGE_OR_GRAMMAR",
                        "SHORTEN_TO_PROVIDER_LIMIT",
                        "FIX_LANGUAGE_OR_GRAMMAR"
                );
    }

    @Test
    void conflictsFailClosedAndRemainReviewable() {
        RuleFinding placeholder = finding(
                "PLACEHOLDER",
                Severity.CRITICAL,
                true,
                "REPLACE_PLACEHOLDER"
        );
        RuleFinding claim = finding(
                "CLAIM",
                Severity.HIGH,
                false,
                "VERIFY_OR_REMOVE_CLAIM"
        );

        var result = assembler.assemble(
                EVALUATION_ID,
                List.of(placeholder, claim),
                Locale.ENGLISH
        );

        assertThat(result.improvementPlan().status())
                .isEqualTo(ImprovementPlanStatus.NOT_AVAILABLE);
        assertThat(result.improvementPlan().reasonCode())
                .isEqualTo(RemediationReason.CONFLICTING_REMEDIATIONS);
        assertThat(result.improvementPlan().orderedFindingIds()).hasSize(2);
        assertThat(result.findings())
                .allSatisfy(item -> {
                    assertThat(item.remediation().status())
                            .isEqualTo(RemediationStatus.NOT_AVAILABLE);
                    assertThat(item.remediation().reasonCode())
                            .isEqualTo(
                                    RemediationReason
                                            .CONFLICTING_REMEDIATIONS
                            );
                    assertThat(item.remediation().guidance()).isNull();
                });
    }

    @Test
    void noSafeActionIsExplicitlyUnavailableForActionableFinding() {
        var result = assembler.assemble(
                EVALUATION_ID,
                List.of(finding(
                        "DUPLICATE",
                        Severity.MEDIUM,
                        false,
                        null
                )),
                Locale.ENGLISH
        );

        assertThat(result.improvementPlan().status())
                .isEqualTo(ImprovementPlanStatus.NOT_AVAILABLE);
        assertThat(result.improvementPlan().reasonCode())
                .isEqualTo(RemediationReason.SAFE_TEMPLATE_UNAVAILABLE);
    }

    @Test
    void rebuildsStoredPlanWithSemanticRemediationAndStablePriority() {
        RuleFinding hardLimit = finding(
                "LIMIT",
                Severity.CRITICAL,
                true,
                "SHORTEN_TO_PROVIDER_LIMIT"
        );
        var deterministic = assembler.assemble(
                EVALUATION_ID,
                List.of(hardLimit),
                Locale.ENGLISH
        ).findings().getFirst();
        UUID semanticId = UUID.fromString(
                "9e0e763f-700a-4bbf-a326-e04f7739370d"
        );
        Remediation semantic = new Remediation(
                RemediationStatus.NEEDS_CONTEXT,
                RemediationReason.REFERENCE_SOURCE_MISSING,
                RemediationAction.VERIFY_OR_REMOVE_CLAIM,
                List.of("title"),
                "Verify the claim or remove it.",
                List.of(RemediationConstraint.DO_NOT_AUTO_APPLY),
                true,
                RemediationSource.SEMANTIC_TEMPLATE,
                RemediationValidationStatus.VALIDATED,
                REMEDIATION_VERSION
        );

        var plan = assembler.assembleStored(
                List.of(
                        new PushImprovementPlanAssembler.StoredFinding(
                                semanticId,
                                Severity.HIGH,
                                false,
                                RemediationAction
                                        .VERIFY_OR_REMOVE_CLAIM.name(),
                                semantic
                        ),
                        new PushImprovementPlanAssembler.StoredFinding(
                                deterministic.findingId(),
                                deterministic.finding().severity(),
                                deterministic.finding().hardGate(),
                                deterministic.finding()
                                        .remediationActionCode(),
                                deterministic.remediation()
                        )
                ),
                Locale.ENGLISH
        );

        assertThat(plan.status())
                .isEqualTo(ImprovementPlanStatus.AVAILABLE);
        assertThat(plan.orderedFindingIds())
                .containsExactly(deterministic.findingId(), semanticId);
        assertThat(plan.summary())
                .startsWith("First: ")
                .contains("provider limit")
                .contains("Verify the claim or remove it.");
    }

    @Test
    void rebuildsStoredUnavailableSemanticPlanWithoutDroppingFinding() {
        UUID semanticId = UUID.fromString(
                "8c6644fd-5ca1-47a1-9958-30f871431b4a"
        );
        Remediation unavailable = new Remediation(
                RemediationStatus.NOT_AVAILABLE,
                RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE,
                null,
                List.of(),
                null,
                List.of(),
                false,
                RemediationSource.SEMANTIC_TEMPLATE,
                RemediationValidationStatus.VALIDATED,
                REMEDIATION_VERSION
        );

        var plan = assembler.assembleStored(
                List.of(new PushImprovementPlanAssembler.StoredFinding(
                        semanticId,
                        Severity.HIGH,
                        false,
                        null,
                        unavailable
                )),
                Locale.ENGLISH
        );

        assertThat(plan.status())
                .isEqualTo(ImprovementPlanStatus.NOT_AVAILABLE);
        assertThat(plan.reasonCode())
                .isEqualTo(
                        RemediationReason.SEMANTIC_EVALUATION_INCOMPLETE
                );
        assertThat(plan.orderedFindingIds()).containsExactly(semanticId);
        assertThat(plan.summary()).isNull();
    }

    private static RuleFinding finding(
            String rule,
            Severity severity,
            boolean hardGate,
            String action
    ) {
        return new RuleFinding(
                rule,
                "rule-v1",
                severity,
                hardGate,
                false,
                List.of(new RuleEvidence(
                        ContentField.TITLE,
                        0,
                        1,
                        "b".repeat(64)
                )),
                action,
                Map.of()
        );
    }

    private static UUID findingId(int index, RuleFinding finding) {
        return PushStableIds.forFact(
                EVALUATION_ID,
                "finding",
                index + ":" + finding.ruleCode()
                        + ":" + finding.ruleVersion()
        );
    }
}
