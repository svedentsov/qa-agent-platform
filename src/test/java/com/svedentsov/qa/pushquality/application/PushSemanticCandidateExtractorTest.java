package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess
        .ExpectedReference;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageReceipt;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialEvaluationService.StageStatus;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.GroundedInitialStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticCandidateExtractorTest {

    private static final UUID PROJECT_ID = id("01");
    private static final UUID RUN_ID = id("02");
    private static final UUID ROW_EVALUATION_ID = id("03");
    private static final Instant RETENTION =
            Instant.parse("2099-01-01T00:00:00Z");
    private static final SemanticContentItem ITEM =
            new SemanticContentItem(
                    "item-1",
                    "a".repeat(64),
                    "ru-RU",
                    "promo",
                    "android-v1",
                    "Скидка 20%",
                    "Только сегодня",
                    List.of()
            );

    private final PushSemanticOutputValidator outputValidator =
            new PushSemanticOutputValidator();
    private final PushEvidenceGroundingValidator evidenceValidator =
            new PushEvidenceGroundingValidator();

    @Test
    void authorsStableCandidateReferencesOnlyFromGroundedOutputs() {
        ValidatedInitialStages initial = new ValidatedInitialStages(
                List.of(
                        grounded(claimOutput()),
                        grounded(languageOutput()),
                        grounded(toneOutput())
                )
        );
        PushSemanticCandidateExtractor extractor =
                new PushSemanticCandidateExtractor();

        var first = extractor.extract(ITEM, initial);
        var replay = extractor.extract(ITEM, initial);

        assertThat(first).hasSize(3);
        assertThat(first.get(0))
                .isInstanceOf(ClaimVerificationCandidate.class);
        assertThat(first.get(1))
                .isInstanceOf(LanguageVerificationCandidate.class);
        assertThat(first.get(2))
                .isInstanceOf(ToneVerificationCandidate.class);
        assertThat(first).extracting(candidate ->
                        candidate.candidateRef())
                .containsExactlyElementsOf(
                        replay.stream()
                                .map(candidate -> candidate.candidateRef())
                                .toList()
                )
                .doesNotHaveDuplicates()
                .allMatch(reference -> reference.matches("[0-9a-f]{64}"));
    }

    @Test
    void acceptsAnExactPartialV4AnalyzerStageSet() {
        ValidatedInitialStages initial = new ValidatedInitialStages(
                List.of(grounded(claimOutput())),
                List.of(SemanticTaskType.CLAIM_EXTRACT)
        );

        var candidates = new PushSemanticCandidateExtractor().extract(
                ITEM,
                initial
        );

        assertThat(initial.contains(SemanticTaskType.CLAIM_EXTRACT)).isTrue();
        assertThat(initial.contains(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).isFalse();
        assertThat(candidates).singleElement().isInstanceOf(
                ClaimVerificationCandidate.class
        );
    }

    private GroundedInitialStage grounded(
            PushSemanticTaskOutput output
    ) {
        ContentTaskInput input = new ContentTaskInput(
                output.taskType(),
                List.of(ITEM)
        );
        PushSemanticBatchAccess access = access(input, output);
        var grounded = evidenceValidator.validate(
                outputValidator.validate(access, input, output)
        );
        UUID executionId = UUID.randomUUID();
        String fingerprint = PushSemanticOutputFingerprint.digest(output);
        StageReceipt receipt = new StageReceipt(
                executionId,
                access.semanticBatchId(),
                output.taskType(),
                access,
                StageStatus.STORED,
                UUID.randomUUID(),
                fingerprint,
                "b".repeat(64),
                "c".repeat(64),
                1,
                false,
                true,
                null,
                false
        );
        return new GroundedInitialStage(receipt, grounded);
    }

    private static PushSemanticBatchAccess access(
            ContentTaskInput input,
            PushSemanticTaskOutput output
    ) {
        SemanticTaskType taskType = output.taskType();
        return new PushSemanticBatchAccess(
                PROJECT_ID,
                RUN_ID,
                EvaluationSubjectType.ROW_REVISION,
                ROW_EVALUATION_ID,
                UUID.randomUUID(),
                UUID.randomUUID(),
                taskType,
                "d".repeat(64),
                PushSemanticTaskInputFingerprint.digest(input),
                versions(output.schemaVersion()),
                RETENTION,
                List.of(new ExpectedReference(
                        ITEM.itemRef(),
                        ITEM.contentHash(),
                        null
                ))
        );
    }

    private static PushSemanticBatchVersions versions(
            String outputSchemaVersion
    ) {
        return new PushSemanticBatchVersions(
                "push-content-v1",
                "prompt-v1",
                "1".repeat(64),
                "rubric-v1",
                "2".repeat(64),
                outputSchemaVersion,
                "3".repeat(64),
                "gpt-oss-20b-local-v1",
                "4".repeat(64),
                "push-remediation-v1",
                PushSemanticBatchSanitizer.VERSION,
                "content-only-v1"
        );
    }

    private static ClaimExtractOutput claimOutput() {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        ITEM.itemRef(),
                        ITEM.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                ClaimType.DISCOUNT,
                                span(SemanticContentField.TITLE, 7, 10, "20%"),
                                "20%",
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private static LanguageRelationOutput languageOutput() {
        return new LanguageRelationOutput(
                "language-relation-v1",
                List.of(new LanguageItemResult(
                        ITEM.itemRef(),
                        ITEM.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new LanguageDimensionSignal(
                                LanguageDimension.CLARITY,
                                1,
                                LanguageRuleCode.UNCLEAR_MESSAGE,
                                span(
                                        SemanticContentField.TITLE,
                                        0,
                                        6,
                                        "Скидка"
                                ),
                                RationaleCode.LOCAL_LANGUAGE_DEFECT
                        )),
                        null
                ))
        );
    }

    private static ToneSafetyOutput toneOutput() {
        return new ToneSafetyOutput(
                "tone-safety-v1",
                List.of(new ToneItemResult(
                        ITEM.itemRef(),
                        ITEM.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new ToneCandidate(
                                ToneCategory.ARTIFICIAL_URGENCY,
                                span(
                                        SemanticContentField.DESCRIPTION,
                                        0,
                                        6,
                                        "Только"
                                ),
                                RationaleCode.PRESSURE_OR_URGENCY
                        )),
                        null
                ))
        );
    }

    private static EvidenceSpan span(
            SemanticContentField field,
            int start,
            int end,
            String excerpt
    ) {
        return new EvidenceSpan(field, start, end, excerpt);
    }

    private static UUID id(String suffix) {
        return UUID.fromString(
                "91000000-0000-0000-0000-0000000000" + suffix
        );
    }
}
