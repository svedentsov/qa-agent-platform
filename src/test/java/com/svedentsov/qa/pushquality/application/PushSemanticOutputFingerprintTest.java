package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationAction;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationConstraint;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationReason;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts
        .RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .AbstainReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimExtractOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .FindingVerifyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ItemResultStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRelationOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationPlanOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RemediationSelection;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneItemResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneSafetyOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticOutputFingerprintTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CONTENT_HASH = "1".repeat(64);
    private static final String OTHER_CONTENT_HASH = "2".repeat(64);

    @Test
    void claimFingerprintCoversReferenceContentStateAndCandidateFields() {
        ClaimExtractOutput baseline = claim(
                "item-1",
                CONTENT_HASH,
                ClaimType.DISCOUNT,
                SemanticContentField.TITLE,
                0,
                4,
                "sale",
                "sale"
        );

        assertAllDifferent(baseline, List.of(
                claim(
                        "item-2",
                        CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "sale",
                        "sale"
                ),
                claim(
                        "item-1",
                        OTHER_CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "sale",
                        "sale"
                ),
                claim(
                        "item-1",
                        CONTENT_HASH,
                        ClaimType.PRICE,
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "sale",
                        "sale"
                ),
                claim(
                        "item-1",
                        CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.DESCRIPTION,
                        0,
                        4,
                        "sale",
                        "sale"
                ),
                claim(
                        "item-1",
                        CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.TITLE,
                        1,
                        4,
                        "sale",
                        "sale"
                ),
                claim(
                        "item-1",
                        CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "deal",
                        "sale"
                ),
                claim(
                        "item-1",
                        CONTENT_HASH,
                        ClaimType.DISCOUNT,
                        SemanticContentField.TITLE,
                        0,
                        4,
                        "sale",
                        "deal"
                ),
                claimNoFindings(),
                claimAbstain(AbstainReason.INSUFFICIENT_CONTEXT),
                claimAbstain(AbstainReason.AMBIGUOUS_INPUT),
                claimWithTwoCandidates()
        ));

        assertFieldsAffectDigest(
                baseline,
                root -> replaceText(
                        root,
                        "schemaVersion",
                        "claim-extract-v2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "itemRef",
                        "item-2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "contentHash",
                        OTHER_CONTENT_HASH
                ),
                root -> replaceText(
                        firstResult(root),
                        "status",
                        "NO_FINDINGS"
                ),
                root -> addCopy(
                        firstResult(root),
                        "claimCandidates"
                ),
                root -> replaceText(
                        firstResult(root),
                        "abstainReason",
                        "AMBIGUOUS_INPUT"
                ),
                root -> replaceText(
                        firstClaimCandidate(root),
                        "claimType",
                        "PRICE"
                ),
                root -> replaceText(
                        firstEvidence(firstClaimCandidate(root)),
                        "field",
                        "description"
                ),
                root -> replaceInteger(
                        firstEvidence(firstClaimCandidate(root)),
                        "startCodePoint",
                        1
                ),
                root -> replaceInteger(
                        firstEvidence(firstClaimCandidate(root)),
                        "endCodePoint",
                        5
                ),
                root -> replaceText(
                        firstEvidence(firstClaimCandidate(root)),
                        "excerpt",
                        "deal"
                ),
                root -> replaceText(
                        firstClaimCandidate(root),
                        "normalizedLiteral",
                        "deal"
                ),
                root -> replaceText(
                        firstClaimCandidate(root),
                        "rationaleCode",
                        "LOCAL_LANGUAGE_DEFECT"
                )
        );
    }

    @Test
    void languageFingerprintCoversSignalAndEvidenceFields() {
        LanguageRelationOutput baseline = language(
                "item-1",
                CONTENT_HASH,
                new LanguageDimensionSignal(
                        LanguageDimension.CLARITY,
                        1,
                        LanguageRuleCode.UNCLEAR_MESSAGE,
                        evidence(
                                SemanticContentField.TITLE,
                                0,
                                4,
                                "text"
                        ),
                        RationaleCode.LOCAL_LANGUAGE_DEFECT
                )
        );

        assertAllDifferent(baseline, List.of(
                language(
                        "item-2",
                        CONTENT_HASH,
                        baseline.results().getFirst().signals().getFirst()
                ),
                language(
                        "item-1",
                        OTHER_CONTENT_HASH,
                        baseline.results().getFirst().signals().getFirst()
                ),
                language(
                        "item-1",
                        CONTENT_HASH,
                        new LanguageDimensionSignal(
                                LanguageDimension.CLARITY,
                                2,
                                LanguageRuleCode.UNCLEAR_MESSAGE,
                                evidence(
                                        SemanticContentField.TITLE,
                                        0,
                                        4,
                                        "text"
                                ),
                                RationaleCode.LOCAL_LANGUAGE_DEFECT
                        )
                ),
                language(
                        "item-1",
                        CONTENT_HASH,
                        new LanguageDimensionSignal(
                                LanguageDimension.AMBIGUITY,
                                1,
                                LanguageRuleCode.AMBIGUOUS_MESSAGE,
                                evidence(
                                        SemanticContentField.DESCRIPTION,
                                        0,
                                        4,
                                        "text"
                                ),
                                RationaleCode.AMBIGUOUS_MEANING
                        )
                ),
                languageNoFindings(),
                languageAbstain(AbstainReason.INSUFFICIENT_CONTEXT),
                languageAbstain(AbstainReason.AMBIGUOUS_INPUT),
                languageWithTwoSignals()
        ));

        assertFieldsAffectDigest(
                baseline,
                root -> replaceText(
                        root,
                        "schemaVersion",
                        "language-relation-v2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "itemRef",
                        "item-2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "contentHash",
                        OTHER_CONTENT_HASH
                ),
                root -> replaceText(
                        firstResult(root),
                        "status",
                        "NO_FINDINGS"
                ),
                root -> addCopy(firstResult(root), "signals"),
                root -> replaceText(
                        firstResult(root),
                        "abstainReason",
                        "AMBIGUOUS_INPUT"
                ),
                root -> replaceText(
                        firstLanguageSignal(root),
                        "dimension",
                        "AMBIGUITY"
                ),
                root -> replaceInteger(
                        firstLanguageSignal(root),
                        "ordinalValue",
                        2
                ),
                root -> replaceText(
                        firstLanguageSignal(root),
                        "ruleCode",
                        "AMBIGUOUS_MESSAGE"
                ),
                root -> replaceText(
                        firstEvidence(firstLanguageSignal(root)),
                        "field",
                        "description"
                ),
                root -> replaceInteger(
                        firstEvidence(firstLanguageSignal(root)),
                        "startCodePoint",
                        1
                ),
                root -> replaceInteger(
                        firstEvidence(firstLanguageSignal(root)),
                        "endCodePoint",
                        5
                ),
                root -> replaceText(
                        firstEvidence(firstLanguageSignal(root)),
                        "excerpt",
                        "other"
                ),
                root -> replaceText(
                        firstLanguageSignal(root),
                        "rationaleCode",
                        "AMBIGUOUS_MEANING"
                )
        );
    }

    @Test
    void toneFingerprintCoversCategoryRationaleAndEvidence() {
        ToneSafetyOutput baseline = tone(
                "item-1",
                CONTENT_HASH,
                new ToneCandidate(
                        ToneCategory.ARTIFICIAL_URGENCY,
                        evidence(
                                SemanticContentField.TITLE,
                                0,
                                4,
                                "now!"
                        ),
                        RationaleCode.PRESSURE_OR_URGENCY
                )
        );

        assertAllDifferent(baseline, List.of(
                tone(
                        "item-2",
                        CONTENT_HASH,
                        baseline.results().getFirst().candidates().getFirst()
                ),
                tone(
                        "item-1",
                        OTHER_CONTENT_HASH,
                        baseline.results().getFirst().candidates().getFirst()
                ),
                tone(
                        "item-1",
                        CONTENT_HASH,
                        new ToneCandidate(
                                ToneCategory.INTRUSIVE_PERSONALIZATION,
                                evidence(
                                        SemanticContentField.DESCRIPTION,
                                        0,
                                        4,
                                        "name"
                                ),
                                RationaleCode.PERSONALIZATION_BOUNDARY
                        )
                ),
                toneNoFindings(),
                toneAbstain(AbstainReason.INSUFFICIENT_CONTEXT),
                toneAbstain(AbstainReason.AMBIGUOUS_INPUT),
                toneWithTwoCandidates()
        ));

        assertFieldsAffectDigest(
                baseline,
                root -> replaceText(
                        root,
                        "schemaVersion",
                        "tone-safety-v2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "itemRef",
                        "item-2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "contentHash",
                        OTHER_CONTENT_HASH
                ),
                root -> replaceText(
                        firstResult(root),
                        "status",
                        "NO_FINDINGS"
                ),
                root -> addCopy(firstResult(root), "candidates"),
                root -> replaceText(
                        firstResult(root),
                        "abstainReason",
                        "AMBIGUOUS_INPUT"
                ),
                root -> replaceText(
                        firstToneCandidate(root),
                        "category",
                        "MANIPULATIVE_PRESSURE"
                ),
                root -> replaceText(
                        firstEvidence(firstToneCandidate(root)),
                        "field",
                        "description"
                ),
                root -> replaceInteger(
                        firstEvidence(firstToneCandidate(root)),
                        "startCodePoint",
                        1
                ),
                root -> replaceInteger(
                        firstEvidence(firstToneCandidate(root)),
                        "endCodePoint",
                        5
                ),
                root -> replaceText(
                        firstEvidence(firstToneCandidate(root)),
                        "excerpt",
                        "later"
                ),
                root -> replaceText(
                        firstToneCandidate(root),
                        "rationaleCode",
                        "PERSONALIZATION_BOUNDARY"
                )
        );
    }

    @Test
    void verifierFingerprintCoversReferenceStatusDecisionAndReason() {
        FindingVerifyOutput baseline = new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        );

        assertAllDifferent(baseline, List.of(
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-2",
                        ItemResultStatus.COMPLETED,
                        VerificationDecision.ACCEPT,
                        VerificationReason.EVIDENCE_SUPPORTS_RULE
                ),
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-1",
                        ItemResultStatus.COMPLETED,
                        VerificationDecision.REJECT,
                        VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
                ),
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-1",
                        ItemResultStatus.ABSTAIN,
                        VerificationDecision.ABSTAIN,
                        VerificationReason.INSUFFICIENT_CONTEXT
                ),
                new FindingVerifyOutput(
                        "finding-verify-v1",
                        "candidate-1",
                        ItemResultStatus.COMPLETED,
                        VerificationDecision.REJECT,
                        VerificationReason.CANDIDATE_OUT_OF_SCOPE
                )
        ));

        assertFieldsAffectDigest(
                baseline,
                root -> replaceText(
                        root,
                        "schemaVersion",
                        "finding-verify-v2"
                ),
                root -> replaceText(
                        root,
                        "candidateRef",
                        "candidate-2"
                ),
                root -> replaceText(root, "status", "ABSTAIN"),
                root -> replaceText(root, "decision", "REJECT"),
                root -> replaceText(
                        root,
                        "reasonCode",
                        "CANDIDATE_OUT_OF_SCOPE"
                )
        );
    }

    @Test
    void remediationFingerprintCoversReferenceStateAndSelectionFields() {
        RemediationPlanOutput baseline = remediation(
                "candidate-1",
                new RemediationSelection(
                        RemediationStatus.NOT_APPLICABLE,
                        RemediationReason.NO_ACTION_REQUIRED,
                        null,
                        List.of(),
                        List.of()
                )
        );

        assertAllDifferent(baseline, List.of(
                remediation(
                        "candidate-2",
                        baseline.results().getFirst().selection()
                ),
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.NOT_AVAILABLE,
                                RemediationReason.SAFE_TEMPLATE_UNAVAILABLE,
                                null,
                                List.of(),
                                List.of()
                        )
                ),
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.AVAILABLE,
                                null,
                                RemediationAction.SHORTEN_TO_PROVIDER_LIMIT,
                                List.of(SemanticContentField.TITLE),
                                List.of(
                                        RemediationConstraint
                                                .RESPECT_PROVIDER_LIMIT,
                                        RemediationConstraint
                                                .DO_NOT_AUTO_APPLY
                                )
                        )
                ),
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.NOT_AVAILABLE,
                                RemediationReason
                                        .SEMANTIC_EVALUATION_INCOMPLETE,
                                null,
                                List.of(),
                                List.of()
                        )
                ),
                new RemediationPlanOutput(
                        "remediation-plan-v1",
                        List.of(new RemediationItemResult(
                                "candidate-1",
                                ItemResultStatus.ABSTAIN,
                                null,
                                AbstainReason.INSUFFICIENT_CONTEXT
                        ))
                ),
                new RemediationPlanOutput(
                        "remediation-plan-v1",
                        List.of(new RemediationItemResult(
                                "candidate-1",
                                ItemResultStatus.ABSTAIN,
                                null,
                                AbstainReason.AMBIGUOUS_INPUT
                        ))
                )
        ));

        RemediationPlanOutput available = remediation(
                "candidate-1",
                availableSelection()
        );
        assertFieldsAffectDigest(
                available,
                root -> replaceText(
                        root,
                        "schemaVersion",
                        "remediation-plan-v2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "candidateRef",
                        "candidate-2"
                ),
                root -> replaceText(
                        firstResult(root),
                        "status",
                        "ABSTAIN"
                ),
                root -> replaceText(
                        firstResult(root),
                        "abstainReason",
                        "AMBIGUOUS_INPUT"
                ),
                root -> replaceText(
                        firstSelection(root),
                        "status",
                        "NEEDS_CONTEXT"
                ),
                root -> replaceText(
                        firstSelection(root),
                        "reasonCode",
                        "REFERENCE_SOURCE_MISSING"
                ),
                root -> replaceText(
                        firstSelection(root),
                        "actionCode",
                        "CLARIFY_BENEFIT_AND_ACTION"
                ),
                root -> replaceArrayText(
                        firstSelection(root),
                        "targetFields",
                        0,
                        "description"
                ),
                root -> replaceArrayText(
                        firstSelection(root),
                        "constraintCodes",
                        0,
                        "PRESERVE_VERIFIED_FACTS"
                ),
                root -> addCopy(root, "results")
        );

        assertAllDifferent(available, List.of(
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.AVAILABLE,
                                null,
                                RemediationAction
                                        .CLARIFY_BENEFIT_AND_ACTION,
                                List.of(SemanticContentField.TITLE),
                                availableSelection().constraintCodes()
                        )
                ),
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.AVAILABLE,
                                null,
                                availableSelection().actionCode(),
                                List.of(
                                        SemanticContentField.DESCRIPTION
                                ),
                                availableSelection().constraintCodes()
                        )
                ),
                remediation(
                        "candidate-1",
                        new RemediationSelection(
                                RemediationStatus.AVAILABLE,
                                null,
                                availableSelection().actionCode(),
                                availableSelection().targetFields(),
                                List.of(
                                        RemediationConstraint
                                                .PRESERVE_VERIFIED_FACTS,
                                        RemediationConstraint
                                                .DO_NOT_AUTO_APPLY
                                )
                        )
                )
        ));
    }

    private void assertFieldsAffectDigest(
            PushSemanticTaskOutput baseline,
            TreeMutation... mutations
    ) {
        ObjectNode baselineTree = MAPPER.valueToTree(baseline);
        String baselineDigest = PushSemanticOutputFingerprint.digest(
                baseline
        );
        assertThat(PushSemanticOutputFingerprint.digestCanonicalTree(
                baseline.taskType(),
                baseline.schemaVersion(),
                baselineTree
        )).isEqualTo(baselineDigest);

        List<String> mutatedDigests = new ArrayList<>();
        for (TreeMutation mutation : mutations) {
            ObjectNode mutatedTree = baselineTree.deepCopy();
            mutation.apply(mutatedTree);
            assertThat(mutatedTree).isNotEqualTo(baselineTree);
            mutatedDigests.add(
                    PushSemanticOutputFingerprint.digestCanonicalTree(
                            baseline.taskType(),
                            baseline.schemaVersion(),
                            mutatedTree
                    )
            );
        }
        assertThat(mutatedDigests)
                .allSatisfy(digest -> assertThat(digest)
                        .isNotEqualTo(baselineDigest))
                .doesNotHaveDuplicates();
    }

    private ObjectNode firstResult(ObjectNode root) {
        return firstArrayObject(root, "results");
    }

    private ObjectNode firstClaimCandidate(ObjectNode root) {
        return firstArrayObject(
                firstResult(root),
                "claimCandidates"
        );
    }

    private ObjectNode firstLanguageSignal(ObjectNode root) {
        return firstArrayObject(firstResult(root), "signals");
    }

    private ObjectNode firstToneCandidate(ObjectNode root) {
        return firstArrayObject(firstResult(root), "candidates");
    }

    private ObjectNode firstSelection(ObjectNode root) {
        return requireObject(firstResult(root), "selection");
    }

    private ObjectNode firstEvidence(ObjectNode candidate) {
        return requireObject(candidate, "evidence");
    }

    private ObjectNode firstArrayObject(
            ObjectNode parent,
            String field
    ) {
        ArrayNode array = requireArray(parent, field);
        assertThat(array).isNotEmpty();
        assertThat(array.get(0).isObject()).isTrue();
        return (ObjectNode) array.get(0);
    }

    private void addCopy(ObjectNode parent, String field) {
        ObjectNode first = firstArrayObject(parent, field);
        requireArray(parent, field).add(first.deepCopy());
    }

    private void replaceText(
            ObjectNode parent,
            String field,
            String replacement
    ) {
        assertThat(parent.has(field))
                .as("serialized field %s", field)
                .isTrue();
        parent.put(field, replacement);
    }

    private void replaceInteger(
            ObjectNode parent,
            String field,
            int replacement
    ) {
        assertThat(parent.has(field))
                .as("serialized field %s", field)
                .isTrue();
        assertThat(parent.get(field).isIntegralNumber()).isTrue();
        parent.put(field, replacement);
    }

    private void replaceArrayText(
            ObjectNode parent,
            String field,
            int index,
            String replacement
    ) {
        ArrayNode array = requireArray(parent, field);
        assertThat(array.size()).isGreaterThan(index);
        array.set(index, MAPPER.valueToTree(replacement));
    }

    private ObjectNode requireObject(
            ObjectNode parent,
            String field
    ) {
        assertThat(parent.has(field))
                .as("serialized object %s", field)
                .isTrue();
        assertThat(parent.get(field).isObject()).isTrue();
        return (ObjectNode) parent.get(field);
    }

    private ArrayNode requireArray(ObjectNode parent, String field) {
        assertThat(parent.has(field))
                .as("serialized array %s", field)
                .isTrue();
        assertThat(parent.get(field).isArray()).isTrue();
        return (ArrayNode) parent.get(field);
    }

    private void assertAllDifferent(
            PushSemanticTaskOutput baseline,
            List<? extends PushSemanticTaskOutput> variants
    ) {
        String baselineDigest = PushSemanticOutputFingerprint.digest(
                baseline
        );
        assertThat(variants)
                .allSatisfy(variant -> assertThat(
                        PushSemanticOutputFingerprint.digest(variant)
                ).isNotEqualTo(baselineDigest))
                .extracting(PushSemanticOutputFingerprint::digest)
                .doesNotHaveDuplicates();
    }

    @FunctionalInterface
    private interface TreeMutation {

        void apply(ObjectNode root);
    }

    private ClaimExtractOutput claim(
            String reference,
            String contentHash,
            ClaimType claimType,
            SemanticContentField field,
            int start,
            int end,
            String excerpt,
            String literal
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        reference,
                        contentHash,
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                claimType,
                                evidence(field, start, end, excerpt),
                                literal,
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private ClaimExtractOutput claimNoFindings() {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );
    }

    private ClaimExtractOutput claimAbstain(AbstainReason reason) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                ))
        );
    }

    private ClaimExtractOutput claimWithTwoCandidates() {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.COMPLETED,
                        List.of(
                                new ClaimCandidate(
                                        ClaimType.DISCOUNT,
                                        evidence(
                                                SemanticContentField.TITLE,
                                                0,
                                                4,
                                                "sale"
                                        ),
                                        "sale",
                                        RationaleCode.EXPLICIT_LITERAL
                                ),
                                new ClaimCandidate(
                                        ClaimType.PRICE,
                                        evidence(
                                                SemanticContentField
                                                        .DESCRIPTION,
                                                5,
                                                10,
                                                "price"
                                        ),
                                        "price",
                                        RationaleCode.EXPLICIT_LITERAL
                                )
                        ),
                        null
                ))
        );
    }

    private LanguageRelationOutput language(
            String reference,
            String contentHash,
            LanguageDimensionSignal signal
    ) {
        return new LanguageRelationOutput(
                "language-relation-v1",
                List.of(new LanguageItemResult(
                        reference,
                        contentHash,
                        ItemResultStatus.COMPLETED,
                        List.of(signal),
                        null
                ))
        );
    }

    private LanguageRelationOutput languageNoFindings() {
        return new LanguageRelationOutput(
                "language-relation-v1",
                List.of(new LanguageItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );
    }

    private LanguageRelationOutput languageAbstain(
            AbstainReason reason
    ) {
        return new LanguageRelationOutput(
                "language-relation-v1",
                List.of(new LanguageItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                ))
        );
    }

    private LanguageRelationOutput languageWithTwoSignals() {
        return new LanguageRelationOutput(
                "language-relation-v1",
                List.of(new LanguageItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.COMPLETED,
                        List.of(
                                new LanguageDimensionSignal(
                                        LanguageDimension.CLARITY,
                                        1,
                                        LanguageRuleCode
                                                .UNCLEAR_MESSAGE,
                                        evidence(
                                                SemanticContentField.TITLE,
                                                0,
                                                4,
                                                "text"
                                        ),
                                        RationaleCode
                                                .LOCAL_LANGUAGE_DEFECT
                                ),
                                new LanguageDimensionSignal(
                                        LanguageDimension.AMBIGUITY,
                                        1,
                                        LanguageRuleCode
                                                .AMBIGUOUS_MESSAGE,
                                        evidence(
                                                SemanticContentField
                                                        .DESCRIPTION,
                                                5,
                                                10,
                                                "other"
                                        ),
                                        RationaleCode.AMBIGUOUS_MEANING
                                )
                        ),
                        null
                ))
        );
    }

    private ToneSafetyOutput tone(
            String reference,
            String contentHash,
            ToneCandidate candidate
    ) {
        return new ToneSafetyOutput(
                "tone-safety-v1",
                List.of(new ToneItemResult(
                        reference,
                        contentHash,
                        ItemResultStatus.COMPLETED,
                        List.of(candidate),
                        null
                ))
        );
    }

    private ToneSafetyOutput toneNoFindings() {
        return new ToneSafetyOutput(
                "tone-safety-v1",
                List.of(new ToneItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );
    }

    private ToneSafetyOutput toneAbstain(AbstainReason reason) {
        return new ToneSafetyOutput(
                "tone-safety-v1",
                List.of(new ToneItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.ABSTAIN,
                        List.of(),
                        reason
                ))
        );
    }

    private ToneSafetyOutput toneWithTwoCandidates() {
        return new ToneSafetyOutput(
                "tone-safety-v1",
                List.of(new ToneItemResult(
                        "item-1",
                        CONTENT_HASH,
                        ItemResultStatus.COMPLETED,
                        List.of(
                                new ToneCandidate(
                                        ToneCategory
                                                .ARTIFICIAL_URGENCY,
                                        evidence(
                                                SemanticContentField.TITLE,
                                                0,
                                                4,
                                                "now!"
                                        ),
                                        RationaleCode
                                                .PRESSURE_OR_URGENCY
                                ),
                                new ToneCandidate(
                                        ToneCategory
                                                .INTRUSIVE_PERSONALIZATION,
                                        evidence(
                                                SemanticContentField
                                                        .DESCRIPTION,
                                                5,
                                                10,
                                                "name!"
                                        ),
                                        RationaleCode
                                                .PERSONALIZATION_BOUNDARY
                                )
                        ),
                        null
                ))
        );
    }

    private RemediationPlanOutput remediation(
            String reference,
            RemediationSelection selection
    ) {
        return new RemediationPlanOutput(
                "remediation-plan-v1",
                List.of(new RemediationItemResult(
                        reference,
                        ItemResultStatus.COMPLETED,
                        selection,
                        null
                ))
        );
    }

    private RemediationSelection availableSelection() {
        return new RemediationSelection(
                RemediationStatus.AVAILABLE,
                null,
                RemediationAction.SHORTEN_TO_PROVIDER_LIMIT,
                List.of(SemanticContentField.TITLE),
                List.of(
                        RemediationConstraint.RESPECT_PROVIDER_LIMIT,
                        RemediationConstraint.DO_NOT_AUTO_APPLY
                )
        );
    }

    private EvidenceSpan evidence(
            SemanticContentField field,
            int start,
            int end,
            String excerpt
    ) {
        return new EvidenceSpan(field, start, end, excerpt);
    }
}
