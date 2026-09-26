package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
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
        .ConfigurableEvaluatorOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorOutcome;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorReasonCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.OutputConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreAnchor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreDirection;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ScoreScale;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticOutputFingerprintTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String CONTENT_HASH = "1".repeat(64);
    private static final String OTHER_CONTENT_HASH = "2".repeat(64);

    @Test
    void everyTaskTypeAndConfigurableShapeHasStableOutputDigest() {
        SemanticContentItem item = new SemanticContentItem(
                "item-1",
                CONTENT_HASH,
                "now!",
                "",
                List.of()
        );
        ContentTaskInput input = new ContentTaskInput(
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                List.of(item)
        );
        ToneSafetyOutput output = tone(
                item.itemRef(),
                item.contentHash(),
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
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
                "push-content-v1",
                "tone-safety-prompt-v1",
                "3".repeat(64),
                "tone-safety-rubric-v1",
                "4".repeat(64),
                "tone-safety-v1",
                "5".repeat(64),
                "local-model-v1",
                "6".repeat(64),
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        input.taskType(),
                        new ModelConfiguration(
                                new BigDecimal("0.35"),
                                1280
                        )
                )
        );
        PushSemanticBatchAccess access = new PushSemanticBatchAccess(
                new UUID(1L, 1L),
                new UUID(2L, 2L),
                EvaluationSubjectType.BATCH_RUN,
                new UUID(2L, 2L),
                new UUID(3L, 3L),
                new UUID(4L, 4L),
                input.taskType(),
                "7".repeat(64),
                PushSemanticTaskInputFingerprint.digest(input),
                versions,
                Instant.parse("2027-01-01T00:00:00Z"),
                List.of(new ExpectedReference(
                        item.itemRef(),
                        item.contentHash(),
                        null
                ))
        );

        PushSemanticOutputValidator.ValidatedOutput validated =
                new PushSemanticOutputValidator().validate(
                        access,
                        input,
                        output
                );
        String digest = PushSemanticOutputFingerprint.digest(
                validated.output()
        );
        assertThat(validated.output())
                .isInstanceOf(ToneSafetyOutput.class);
        assertThat(digest).isEqualTo(
                "c4c53b97b81a334eb69ac7fa7c6992987cfc8343681417927e36c9c76b2aa748"
        );

        PushSemanticOutputValidator validator =
                new PushSemanticOutputValidator();
        SemanticContentItem claimItem = new SemanticContentItem(
                "item-1",
                CONTENT_HASH,
                "ordinary copy",
                "",
                List.of()
        );
        ContentTaskInput claimInput = new ContentTaskInput(
                SemanticTaskType.CLAIM_EXTRACT,
                List.of(claimItem)
        );
        captureDigest(
                validator,
                claimInput,
                claimNoFindings(),
                2,
                "97c50aa1cf1bcb73968f1bec0ace7452743bfbab6a5c0bba55efa218438ca5ca"
        );

        ContentTaskInput languageInput = new ContentTaskInput(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                List.of(claimItem)
        );
        captureDigest(
                validator,
                languageInput,
                languageNoFindings(),
                3,
                "f032ca2b09c41f1f3989512d61b8831356c7e0d034afdaa5f78fc2814f7224df"
        );

        SemanticContentItem verificationItem = new SemanticContentItem(
                "verify-item",
                OTHER_CONTENT_HASH,
                "ordinary copy",
                "",
                List.of()
        );
        ClaimCandidate verificationClaim = new ClaimCandidate(
                ClaimType.PRICE,
                evidence(
                        SemanticContentField.TITLE,
                        0,
                        8,
                        "ordinary"
                ),
                "ordinary",
                RationaleCode.EXPLICIT_LITERAL
        );
        ClaimVerificationCandidate verificationCandidate =
                new ClaimVerificationCandidate(
                        "candidate-1",
                        verificationItem.itemRef(),
                        verificationItem.contentHash(),
                        verificationClaim
                );
        FindingVerifyTaskInput verificationInput =
                new FindingVerifyTaskInput(
                        verificationItem,
                        verificationCandidate
                );
        FindingVerifyOutput verificationOutput = new FindingVerifyOutput(
                "finding-verify-v1",
                verificationCandidate.candidateRef(),
                ItemResultStatus.COMPLETED,
                VerificationDecision.REJECT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
        );
        captureDigest(
                validator,
                verificationInput,
                verificationOutput,
                4,
                "0f1e474eef1ba4bd70c29e438581eaf99647e81b9c1dcf5365ecf19f5b093948"
        );

        captureCategoricalDigest(validator);
        captureNumericDigest(validator);
    }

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

    private void captureDigest(
            PushSemanticOutputValidator validator,
            SemanticTaskInput input,
            PushSemanticTaskOutput output,
            int sequence,
            String expectedDigest
    ) {
        PushSemanticOutputValidator.ValidatedOutput validated =
                validator.validate(access(input, output, sequence), input, output);
        String digest = PushSemanticOutputFingerprint.digest(
                validated.output()
        );
        assertThat(digest).isEqualTo(expectedDigest);
    }

    private static PushSemanticBatchAccess access(
            SemanticTaskInput input,
            PushSemanticTaskOutput output,
            int sequence
    ) {
        PushSemanticBatchVersions versions = new PushSemanticBatchVersions(
                "push-content-v1",
                "semantic-vector-prompt-v1",
                "3".repeat(64),
                "semantic-vector-rubric-v1",
                "4".repeat(64),
                output.schemaVersion(),
                "5".repeat(64),
                "local-model-v1",
                "6".repeat(64),
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1",
                PushSemanticResolvedInferenceManifest.resolve(
                        input.taskType(),
                        ModelConfiguration.DEFAULT
                )
        );
        UUID runId = new UUID(20L, 20L);
        return new PushSemanticBatchAccess(
                new UUID(10L, 10L),
                runId,
                EvaluationSubjectType.BATCH_RUN,
                runId,
                new UUID(30L, sequence),
                new UUID(40L, sequence),
                input.taskType(),
                "7".repeat(64),
                PushSemanticTaskInputFingerprint.digest(input),
                versions,
                Instant.parse("2027-01-01T00:00:00Z"),
                expectedReferences(input)
        );
    }

    private static List<ExpectedReference> expectedReferences(
            SemanticTaskInput input
    ) {
        return switch (input) {
            case ContentTaskInput content -> content.items().stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case ConfigurableEvaluatorTaskInput evaluator -> evaluator.items()
                    .stream()
                    .map(item -> new ExpectedReference(
                            item.itemRef(),
                            item.contentHash(),
                            null
                    ))
                    .toList();
            case FindingVerifyTaskInput verification -> List.of(
                    new ExpectedReference(
                            verification.item().itemRef(),
                            verification.item().contentHash(),
                            verification.candidate().candidateRef()
                    )
            );
        };
    }

    private void captureCategoricalDigest(
            PushSemanticOutputValidator validator
    ) {
        EvaluatorRuleGroup family = EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
        EvaluatorRuleCode ruleCode = EvaluatorRuleCode.of(
                "CHECK_SIMPLE_LANGUAGE",
                family
        );
        SemanticContentItem content = new SemanticContentItem(
                "category-item",
                CONTENT_HASH,
                "plain copy",
                "",
                List.of()
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "category-item",
                content.contentHash(),
                ruleCode,
                content,
                List.of(new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        5,
                        "plain"
                ))
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        family,
                        "style-guide-v1",
                        List.of(item),
                        null,
                        RuntimeConfiguration.DEFAULT_LLM
                );
        ConfigurableEvaluatorOutput output = new ConfigurableEvaluatorOutput(
                OutputConfiguration.CATEGORICAL_SCHEMA_VERSION,
                family,
                input.evaluatorVersion(),
                List.of(new ConfigurableEvaluatorResult(
                        item.itemRef(),
                        item.contentHash(),
                        ruleCode,
                        EvaluatorOutcome.COMPLIANT,
                        EvaluatorReasonCode.RULE_COMPLIANT,
                        null,
                        null,
                        null
                ))
        );
        captureDigest(
                validator,
                input,
                output,
                5,
                "1b184d3699a44ae758fe40eb31e69f221789848c73d319dd8a779cc94d31c691"
        );
    }

    private void captureNumericDigest(
            PushSemanticOutputValidator validator
    ) {
        EvaluatorRuleGroup family = EvaluatorRuleGroup.valueOf("STYLE");
        EvaluatorRuleCode ruleCode = EvaluatorRuleCode.of(
                "QUALITY_FRIENDLY",
                family
        );
        String contentHash = "a".repeat(64);
        SemanticContentItem content = new SemanticContentItem(
                "evaluator:item-1",
                contentHash,
                "Bad title Bad",
                "Description",
                List.of()
        );
        ConfigurableEvaluatorItem item = new ConfigurableEvaluatorItem(
                "evaluator:item-1",
                contentHash,
                ruleCode,
                content,
                List.of(new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        3,
                        "Bad"
                ))
        );
        List<BigDecimal> allowedScores = List.of(
                BigDecimal.ZERO,
                new BigDecimal("0.5"),
                BigDecimal.ONE
        );
        ScoreScale scoreScale = new ScoreScale(
                ScoreScale.LEGACY_VERSION,
                ScoreDirection.HIGHER_IS_BETTER,
                null,
                allowedScores,
                List.of(
                        new ScoreAnchor(
                                BigDecimal.ZERO,
                                "Low",
                                "Criterion is not met"
                        ),
                        new ScoreAnchor(
                                new BigDecimal("0.5"),
                                "Middle",
                                "Criterion is partly met"
                        ),
                        new ScoreAnchor(
                                BigDecimal.ONE,
                                "High",
                                "Criterion is fully met"
                        )
                )
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                new OutputConfiguration(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        Set.of(),
                        false,
                        scoreScale
                ),
                FailureAction.MARK_FAILED,
                null,
                null
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        family,
                        "evaluator-version:test:score-v2",
                        List.of(item),
                        "b".repeat(64),
                        runtime
                );
        ConfigurableEvaluatorScoreOutput output =
                new ConfigurableEvaluatorScoreOutput(
                        OutputConfiguration.NUMERIC_SCHEMA_VERSION,
                        family,
                        input.evaluatorVersion(),
                        List.of(new ConfigurableEvaluatorScoreResult(
                                item.itemRef(),
                                contentHash,
                                ruleCode,
                                new BigDecimal("0.5"),
                                "A bounded explanation of the numeric score.",
                                List.of(new EvaluatorScoreEvidence(
                                        SemanticContentField.TITLE,
                                        "Bad",
                                        2
                                ))
                        ))
                );
        captureDigest(
                validator,
                input,
                output,
                6,
                "f7632c8f91cf99d5a4bba4e609cba143d9d6c2261abf4a62a4f196815f457ef8"
        );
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

    private EvidenceSpan evidence(
            SemanticContentField field,
            int start,
            int end,
            String excerpt
    ) {
        return new EvidenceSpan(field, start, end, excerpt);
    }
}
