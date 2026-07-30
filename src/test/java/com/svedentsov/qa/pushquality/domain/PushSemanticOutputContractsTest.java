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
}
