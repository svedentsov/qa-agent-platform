package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushSemanticOutputContractsTest {

    private static final String CONTENT_HASH =
            "0123456789abcdef0123456789abcdef"
                    + "0123456789abcdef0123456789abcdef";

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void deserializesCanonicalClaimWireContractWithoutJudgeFields()
            throws Exception {
        ClaimExtractOutput output = mapper.readValue("""
                {
                  "schemaVersion": "claim-extract-v1",
                  "results": [{
                    "itemRef": "item-1",
                    "contentHash": "%s",
                    "status": "COMPLETED",
                    "claimCandidates": [{
                      "claimType": "DISCOUNT",
                      "evidence": {
                        "field": "title",
                        "startCodePoint": 7,
                        "endCodePoint": 10,
                        "excerpt": "20%%"
                      },
                      "normalizedLiteral": "20%%",
                      "rationaleCode": "EXPLICIT_LITERAL"
                    }],
                    "abstainReason": null
                  }]
                }
                """.formatted(CONTENT_HASH), ClaimExtractOutput.class);

        assertThat(output.taskType())
                .isEqualTo(SemanticTaskType.CLAIM_EXTRACT);
        assertThat(output.results().getFirst().contentHash())
                .isEqualTo(CONTENT_HASH);
        assertThat(output.results().getFirst()
                .claimCandidates().getFirst().normalizedLiteral())
                .isEqualTo("20%");
        assertThat(ClaimExtractOutput.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly(
                        "schemaVersion",
                        "results"
                )
                .doesNotContain(
                        "semanticTaskType",
                        "score",
                        "severity",
                        "verdict",
                        "confidence",
                        "guidance",
                        "rewrittenContent"
                );
    }

    @Test
    void rejectsWrongTaskHeaderAndDuplicateOrMissingCoverage() {
        ClaimItemResult item = new ClaimItemResult(
                "item-1",
                CONTENT_HASH,
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
        );
        assertThatThrownBy(() -> new ClaimExtractOutput(
                "language-relation-v1",
                List.of(item)
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClaimExtractOutput(
                "claim-extract-v1",
                List.of()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("coverage");
        assertThatThrownBy(() -> new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(item, item)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unique");
    }

    @Test
    void enforcesOrdinalEvidenceAndVerificationState() {
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                4,
                "тест"
        );
        assertThatThrownBy(() -> new LanguageDimensionSignal(
                LanguageDimension.CLARITY,
                0,
                PushSemanticOutputContracts.LanguageRuleCode.UNCLEAR_MESSAGE,
                evidence,
                PushSemanticOutputContracts.RationaleCode.LOCAL_LANGUAGE_DEFECT
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void remediationSelectionCannotCarryFreeTextOrIncompleteAction() {
        assertThat(RemediationSelection.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly(
                        "status",
                        "reasonCode",
                        "actionCode",
                        "targetFields",
                        "constraintCodes"
                )
                .doesNotContain("guidance", "rewrite", "source", "verdict");
        assertThatThrownBy(() -> new RemediationSelection(
                RemediationStatus.AVAILABLE,
                null,
                RemediationAction.FIX_LANGUAGE_OR_GRAMMAR,
                List.of(SemanticContentField.TITLE),
                List.of()
        )).isInstanceOf(IllegalArgumentException.class);

        var valid = new RemediationSelection(
                RemediationStatus.AVAILABLE,
                null,
                RemediationAction.FIX_LANGUAGE_OR_GRAMMAR,
                List.of(SemanticContentField.TITLE),
                List.of(RemediationConstraint.DO_NOT_AUTO_APPLY)
        );
        assertThat(valid.actionCode())
                .isEqualTo(RemediationAction.FIX_LANGUAGE_OR_GRAMMAR);
    }

    @Test
    void preservesExactEvidenceAndLiteralWithoutHeuristicRepair() {
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                5,
                " 20% "
        );
        ClaimCandidate candidate = new ClaimCandidate(
                ClaimType.DISCOUNT,
                evidence,
                " 20% ",
                PushSemanticOutputContracts.RationaleCode.EXPLICIT_LITERAL
        );

        assertThat(evidence.excerpt()).isEqualTo(" 20% ");
        assertThat(candidate.normalizedLiteral()).isEqualTo(" 20% ");
    }

    @Test
    void usesCodePointLengthsAndLowercaseContentFieldWireValues()
            throws Exception {
        String emojiExcerpt = "😀".repeat(512);
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.DESCRIPTION,
                0,
                512,
                emojiExcerpt
        );

        assertThat(evidence.excerpt()).isEqualTo(emojiExcerpt);
        assertThat(mapper.writeValueAsString(evidence))
                .contains("\"field\":\"description\"");
        assertThat(mapper.readValue("""
                {
                  "field": "title",
                  "startCodePoint": 0,
                  "endCodePoint": 1,
                  "excerpt": "x"
                }
                """, EvidenceSpan.class).field())
                .isEqualTo(SemanticContentField.TITLE);
    }

    @Test
    void evidenceRequiresANonEmptyForwardCodePointRange() {
        assertThatThrownBy(() -> new EvidenceSpan(
                SemanticContentField.TITLE,
                4,
                4,
                "x"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offsets");
        assertThatThrownBy(() -> new EvidenceSpan(
                SemanticContentField.TITLE,
                5,
                4,
                "x"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offsets");

        assertThat(new EvidenceSpan(
                SemanticContentField.DESCRIPTION,
                32_767,
                32_768,
                "x"
        ).endCodePoint()).isEqualTo(32_768);
    }

    @Test
    void findingVerifierUsesTheCanonicalFlatEnvelope() {
        FindingVerifyOutput output = new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        );

        assertThat(output.taskType())
                .isEqualTo(SemanticTaskType.FINDING_VERIFY);
        assertThat(FindingVerifyOutput.class.getRecordComponents())
                .extracting(component -> component.getName())
                .containsExactly(
                        "schemaVersion",
                        "candidateRef",
                        "status",
                        "decision",
                        "reasonCode"
                )
                .doesNotContain("results", "evidenceSupportStatus");
    }

    @Test
    void languageOutputRemainsDistinctFromClaimOutput() {
        var result = new PushSemanticOutputContracts.LanguageItemResult(
                "item-1",
                CONTENT_HASH,
                ItemResultStatus.NO_FINDINGS,
                List.of(),
                null
        );
        var output = new LanguageRelationOutput(
                "language-relation-v1",
                List.of(result)
        );

        assertThat(output.results()).containsExactly(result);
        assertThat(LanguageRelationOutput.class)
                .isNotEqualTo(ClaimExtractOutput.class);
    }

    @Test
    void configurableEvaluatorUsesAnOpenFamilyScopedContract() throws Exception {
        ConfigurableEvaluatorOutput output = mapper.readValue(("""
                {
                  "schemaVersion": "configurable-evaluator-v1",
                  "evaluatorGroup": "STYLE",
                  "evaluatorVersion": "style-check-v1",
                  "results": [{
                    "itemRef": "item-1",
                    "contentHash": "%s",
                    "ruleCode": "CHECK_SIMPLE_LANGUAGE",
                    "outcome": "VIOLATION",
                    "reasonCode": "RULE_VIOLATION_OBSERVED",
                    "evidence": {
                      "field": "description",
                      "startCodePoint": 0,
                      "endCodePoint": 8,
                      "excerpt": "Сложный "
                    },
                    "rationaleCode": "DIRECT_RULE_EVIDENCE",
                    "abstainReason": null
                  }]
                }
                """).formatted(CONTENT_HASH), ConfigurableEvaluatorOutput.class);

        assertThat(output.taskType())
                .isEqualTo(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE);
        assertThat(output.evaluatorGroup()).isEqualTo(
                EvaluatorRuleGroup.valueOf("STYLE")
        );
        assertThat(output.results().getFirst().evidence().excerpt())
                .isEqualTo("Сложный ");
        assertThat(ConfigurableEvaluatorOutput.class).isNotEqualTo(
                PushSemanticOutputContracts.ToneSafetyOutput.class
        );
        assertThat(EvaluatorOutcome.values())
                .extracting(Enum::name)
                .doesNotContain("NOT_APPLICABLE");
    }

    @Test
    void acceptsEvaluatorAndGroupCodesThatAreNotCompiledIntoJava()
            throws Exception {
        ConfigurableEvaluatorOutput output = mapper.readValue(("""
                {
                  "schemaVersion": "configurable-evaluator-v1",
                  "evaluatorGroup": "CUSTOM_FACTS",
                  "evaluatorVersion": "custom-facts-v1",
                  "results": [{
                    "itemRef": "item-1",
                    "contentHash": "%s",
                    "ruleCode": "CHECK_FACTS",
                    "outcome": "COMPLIANT",
                    "reasonCode": "RULE_COMPLIANT",
                    "evidence": null,
                    "rationaleCode": null,
                    "abstainReason": null
                  }]
                }
                """).formatted(CONTENT_HASH), ConfigurableEvaluatorOutput.class);

        assertThat(output.evaluatorGroup().name()).isEqualTo("CUSTOM_FACTS");
        assertThat(output.results().getFirst().ruleCode().name())
                .isEqualTo("CHECK_FACTS");
        assertThat(mapper.writeValueAsString(output))
                .contains("\"evaluatorGroup\":\"CUSTOM_FACTS\"")
                .contains("\"ruleCode\":\"CHECK_FACTS\"");
    }

    @Test
    void evaluatorEvidenceExistsOnlyForNegativeOutcomes() {
        EvidenceSpan evidence = new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                4,
                "тест"
        );
        assertThatThrownBy(() -> result(
                EvaluatorOutcome.COMPLIANT,
                EvaluatorReasonCode.RULE_COMPLIANT,
                evidence,
                EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result(
                EvaluatorOutcome.VIOLATION,
                EvaluatorReasonCode.RULE_VIOLATION_OBSERVED,
                null,
                EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                null
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> result(
                EvaluatorOutcome.ABSTAIN,
                null,
                evidence,
                null,
                PushSemanticOutputContracts.AbstainReason.AMBIGUOUS_INPUT
        )).isInstanceOf(IllegalArgumentException.class);

        assertThat(result(
                EvaluatorOutcome.MINOR_DEVIATION,
                EvaluatorReasonCode.MINOR_DEVIATION_OBSERVED,
                evidence,
                EvaluatorRationaleCode.DIRECT_RULE_EVIDENCE,
                null
        ).evidence()).isEqualTo(evidence);
        assertThat(result(
                EvaluatorOutcome.REVIEW,
                EvaluatorReasonCode.MANUAL_REVIEW_REQUIRED,
                null,
                null,
                null
        ).evidence()).isNull();
        assertThat(result(
                EvaluatorOutcome.ABSTAIN,
                null,
                null,
                null,
                PushSemanticOutputContracts.AbstainReason.AMBIGUOUS_INPUT
        ).abstainReason()).isEqualTo(
                PushSemanticOutputContracts.AbstainReason.AMBIGUOUS_INPUT
        );
    }

    @Test
    void configurableEvaluatorEnforcesFamilyAndEightItemBounds() {
        ConfigurableEvaluatorResult style = result(
                EvaluatorOutcome.COMPLIANT,
                EvaluatorReasonCode.RULE_COMPLIANT,
                null,
                null,
                null
        );
        assertThatThrownBy(() -> new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                EvaluatorRuleGroup.valueOf("PROMO"),
                "promo-check-v1",
                List.of(style)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("rule family");

        List<ConfigurableEvaluatorResult> nine = java.util.stream.IntStream
                .range(0, 9)
                .mapToObj(index -> new ConfigurableEvaluatorResult(
                        "item-" + index,
                        "%064x".formatted(index + 1),
                        code("CHECK_SIMPLE_LANGUAGE", "STYLE"),
                        EvaluatorOutcome.COMPLIANT,
                        EvaluatorReasonCode.RULE_COMPLIANT,
                        null,
                        null,
                        null
                ))
                .toList();
        assertThatThrownBy(() -> new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                EvaluatorRuleGroup.valueOf("STYLE"),
                "style-check-v1",
                nine
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("bounded");
    }

    @Test
    void configurableEvaluatorAllowsSharedHashButRejectsDuplicateItemRef() {
        ConfigurableEvaluatorResult simpleLanguage = result(
                EvaluatorOutcome.COMPLIANT,
                EvaluatorReasonCode.RULE_COMPLIANT,
                null,
                null,
                null
        );
        ConfigurableEvaluatorResult conciseStyle = new ConfigurableEvaluatorResult(
                "item-2",
                CONTENT_HASH,
                code("CHECK_CONCISE_STYLE", "STYLE"),
                EvaluatorOutcome.COMPLIANT,
                EvaluatorReasonCode.RULE_COMPLIANT,
                null,
                null,
                null
        );

        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                EvaluatorRuleGroup.valueOf("STYLE"),
                "style-check-v1",
                List.of(simpleLanguage, conciseStyle)
        );
        assertThat(output.results()).hasSize(2);

        ConfigurableEvaluatorResult duplicateItemRef = new ConfigurableEvaluatorResult(
                simpleLanguage.itemRef(),
                CONTENT_HASH,
                code("CHECK_CONCISE_STYLE", "STYLE"),
                EvaluatorOutcome.COMPLIANT,
                EvaluatorReasonCode.RULE_COMPLIANT,
                null,
                null,
                null
        );
        assertThatThrownBy(() -> new ConfigurableEvaluatorOutput(
                "configurable-evaluator-v1",
                EvaluatorRuleGroup.valueOf("STYLE"),
                "style-check-v1",
                List.of(simpleLanguage, duplicateItemRef)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("references must be unique");
    }

    private static ConfigurableEvaluatorResult result(
            EvaluatorOutcome outcome,
            EvaluatorReasonCode reason,
            EvidenceSpan evidence,
            EvaluatorRationaleCode rationale,
            PushSemanticOutputContracts.AbstainReason abstainReason
    ) {
        return new ConfigurableEvaluatorResult(
                "item-1",
                CONTENT_HASH,
                code("CHECK_SIMPLE_LANGUAGE", "STYLE"),
                outcome,
                reason,
                evidence,
                rationale,
                abstainReason
        );
    }

    private static EvaluatorRuleCode code(String code, String family) {
        return EvaluatorRuleCode.of(
                code,
                EvaluatorRuleGroup.valueOf(family)
        );
    }
}
