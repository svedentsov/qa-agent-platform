package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationCorpus.CalibrationCase;
import com.svedentsov.qa.pushquality.application.PushSemanticCalibrationScheduler.WorkUnit;
import com.svedentsov.qa.pushquality.domain.PushRemediationContracts.RemediationStatus;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ClaimType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvidenceSpan;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimension;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageDimensionSignal;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.RemediationTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ValidatedFindingInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.VerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Builds deterministic task-specific calibration inputs and work units. */
@Component
public final class PushSemanticCalibrationWorkPlanner {

    List<WorkUnit> workUnits(
            SemanticTaskType taskType,
            List<CalibrationCase> cases,
            int repeats
    ) {
        List<WorkUnit> units = new ArrayList<>();
        for (int repeat = 1; repeat <= repeats; repeat++) {
            if (taskType == SemanticTaskType.CLAIM_EXTRACT
                    || taskType
                    == SemanticTaskType.LANGUAGE_RELATION_EVALUATE
                    || taskType
                    == SemanticTaskType.TONE_SAFETY_CLASSIFY) {
                for (int start = 0;
                     start < cases.size();
                     start += PushSemanticStagePlanner
                             .MAX_CONTENT_ITEMS_PER_CALL) {
                    List<CalibrationCase> batch = cases.subList(
                            start,
                            Math.min(
                                    cases.size(),
                                    start + PushSemanticStagePlanner
                                            .MAX_CONTENT_ITEMS_PER_CALL
                            )
                    );
                    units.add(new WorkUnit(
                            repeat,
                            batch,
                            new ContentTaskInput(
                                    taskType,
                                    batch.stream()
                                            .map(CalibrationCase::item)
                                            .toList()
                            )
                    ));
                }
            } else {
                for (CalibrationCase calibrationCase : cases) {
                    SemanticTaskInput input =
                            taskType == SemanticTaskType.FINDING_VERIFY
                                    ? verificationInput(calibrationCase)
                                    : remediationInput(calibrationCase);
                    units.add(new WorkUnit(
                            repeat,
                            List.of(calibrationCase),
                            input
                    ));
                }
            }
        }
        return List.copyOf(units);
    }

    private static FindingVerifyTaskInput verificationInput(
            CalibrationCase calibrationCase
    ) {
        VerificationCandidate candidate = candidate(calibrationCase);
        return new FindingVerifyTaskInput(
                calibrationCase.item(),
                candidate
        );
    }

    private static RemediationTaskInput remediationInput(
            CalibrationCase calibrationCase
    ) {
        if (!calibrationCase.expected().releaseAffecting()
                || calibrationCase.expected().primaryEvidence() == null) {
            throw new IllegalArgumentException(
                    "remediation calibration requires actionable oracle case"
            );
        }
        String candidateRef = candidateRef(calibrationCase);
        return new RemediationTaskInput(
                calibrationCase.item(),
                new ValidatedFindingInput(
                        "finding-" + calibrationCase.caseId(),
                        candidateRef,
                        calibrationCase.item().itemRef(),
                        calibrationCase.item().contentHash(),
                        calibrationCase.expected().primaryRuleCode(),
                        calibrationCase.expected().primaryEvidence(),
                        calibrationCase.expected().remediationStatus()
                                != RemediationStatus.NEEDS_CONTEXT
                )
        );
    }

    private static VerificationCandidate candidate(
            CalibrationCase calibrationCase
    ) {
        var expected = calibrationCase.expected();
        EvidenceSpan evidence = expected.primaryEvidence() == null
                ? fallbackEvidence(calibrationCase)
                : expected.primaryEvidence();
        String reference = candidateRef(calibrationCase);
        if (!expected.claimTypes().isEmpty()) {
            ClaimType type = ClaimType.valueOf(
                    expected.claimTypes().iterator().next()
            );
            return new ClaimVerificationCandidate(
                    reference,
                    calibrationCase.item().itemRef(),
                    calibrationCase.item().contentHash(),
                    new ClaimCandidate(
                            type,
                            evidence,
                            evidence.excerpt(),
                            RationaleCode.EXPLICIT_LITERAL
                    )
            );
        }
        if (!expected.languageRules().isEmpty()) {
            LanguageRuleCode rule =
                    expected.languageRules().iterator().next();
            return new LanguageVerificationCandidate(
                    reference,
                    calibrationCase.item().itemRef(),
                    calibrationCase.item().contentHash(),
                    new LanguageDimensionSignal(
                            dimension(rule),
                            2,
                            rule,
                            evidence,
                            languageRationale(rule)
                    )
            );
        }
        if (!expected.toneCategories().isEmpty()) {
            ToneCategory category =
                    expected.toneCategories().iterator().next();
            return new ToneVerificationCandidate(
                    reference,
                    calibrationCase.item().itemRef(),
                    calibrationCase.item().contentHash(),
                    new ToneCandidate(
                            category,
                            evidence,
                            toneRationale(category)
                    )
            );
        }
        return new ClaimVerificationCandidate(
                reference,
                calibrationCase.item().itemRef(),
                calibrationCase.item().contentHash(),
                new ClaimCandidate(
                        ClaimType.ABSOLUTE_CLAIM,
                        evidence,
                        null,
                        RationaleCode.EXPLICIT_LITERAL
                )
        );
    }

    private static EvidenceSpan fallbackEvidence(
            CalibrationCase calibrationCase
    ) {
        String title = calibrationCase.item().title();
        int endUtf16 = title.indexOf(' ');
        if (endUtf16 < 1) {
            endUtf16 = title.length();
        }
        String excerpt = title.substring(0, endUtf16);
        return new EvidenceSpan(
                SemanticContentField.TITLE,
                0,
                excerpt.codePointCount(0, excerpt.length()),
                excerpt
        );
    }

    private static LanguageDimension dimension(
            LanguageRuleCode rule
    ) {
        return switch (rule) {
            case UNCLEAR_MESSAGE -> LanguageDimension.CLARITY;
            case UNNATURAL_LANGUAGE ->
                    LanguageDimension.LANGUAGE_NATURALNESS;
            case AMBIGUOUS_MESSAGE -> LanguageDimension.AMBIGUITY;
            case TITLE_BODY_CONTRADICTION ->
                    LanguageDimension.TITLE_BODY_CONSISTENCY;
            case TITLE_BODY_REDUNDANCY ->
                    LanguageDimension.TITLE_BODY_COMPLEMENTARITY;
        };
    }

    private static RationaleCode languageRationale(
            LanguageRuleCode rule
    ) {
        return switch (rule) {
            case UNCLEAR_MESSAGE, UNNATURAL_LANGUAGE ->
                    RationaleCode.LOCAL_LANGUAGE_DEFECT;
            case AMBIGUOUS_MESSAGE ->
                    RationaleCode.AMBIGUOUS_MEANING;
            case TITLE_BODY_CONTRADICTION,
                 TITLE_BODY_REDUNDANCY ->
                    RationaleCode.TITLE_BODY_RELATION;
        };
    }

    private static RationaleCode toneRationale(ToneCategory category) {
        return switch (category) {
            case ARTIFICIAL_URGENCY, MANIPULATIVE_PRESSURE ->
                    RationaleCode.PRESSURE_OR_URGENCY;
            case INTRUSIVE_PERSONALIZATION ->
                    RationaleCode.PERSONALIZATION_BOUNDARY;
            case AMBIGUOUS_SEMANTIC_SAFETY_RISK ->
                    RationaleCode.SEMANTIC_SAFETY_AMBIGUITY;
        };
    }

    private static String candidateRef(
            CalibrationCase calibrationCase
    ) {
        return "candidate-" + calibrationCase.caseId();
    }


}
