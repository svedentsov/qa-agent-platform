package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ClaimCandidate;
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
        .LanguageRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ToneCategory;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationDecision;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .VerificationReason;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ClaimVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .FindingVerifyTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ToneVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicVerificationProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicVerificationProjector projector =
            new PushSemanticDeterministicVerificationProjector();

    @Test
    void acceptsExactMachineVerifiableClaimAfterModelFalseReject() {
        SemanticContentItem item = item(
                "Скидка 20% завтра",
                "Подробности доступны",
                List.of()
        );
        ClaimCandidate claim = new ClaimCandidate(
                ClaimType.DISCOUNT,
                span(SemanticContentField.TITLE, item.title(), 0, 10),
                "20%",
                RationaleCode.EXPLICIT_LITERAL
        );
        var input = new FindingVerifyTaskInput(
                item,
                new ClaimVerificationCandidate(
                        "candidate-1",
                        item.itemRef(),
                        item.contentHash(),
                        claim
                )
        );

        assertAccepted(projector.project(input, rejected()));
    }

    @Test
    void acceptsExactMachineVerifiableLanguageSignal() {
        String title = "Для темы сделайте это сегодня";
        String description = "Продолжение находится в приложении";
        SemanticContentItem item = item(
                title,
                description,
                PushSemanticDeterministicSignalEnricher.enrich(
                        List.of(),
                        "ru-RU",
                        title,
                        description
                )
        );
        String excerpt = "сделайте это";
        int start = title.indexOf(excerpt);
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.CLARITY,
                2,
                LanguageRuleCode.UNCLEAR_MESSAGE,
                span(
                        SemanticContentField.TITLE,
                        title,
                        start,
                        start + excerpt.length()
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );
        var input = new FindingVerifyTaskInput(
                item,
                new LanguageVerificationCandidate(
                        "candidate-1",
                        item.itemRef(),
                        item.contentHash(),
                        signal
                )
        );

        assertAccepted(projector.project(input, rejected()));
    }

    @Test
    void leavesUnsupportedToneAndNonEvidenceRejectionsUntouched() {
        SemanticContentItem item = item(
                "Покупка доступна",
                "Подробности доступны",
                List.of()
        );
        ToneCandidate tone = new ToneCandidate(
                ToneCategory.MANIPULATIVE_PRESSURE,
                span(
                        SemanticContentField.TITLE,
                        item.title(),
                        0,
                        item.title().length()
                ),
                RationaleCode.PRESSURE_OR_URGENCY
        );
        var input = new FindingVerifyTaskInput(
                item,
                new ToneVerificationCandidate(
                        "candidate-1",
                        item.itemRef(),
                        item.contentHash(),
                        tone
                )
        );
        FindingVerifyOutput rejected = rejected();
        FindingVerifyOutput outOfScope = new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.REJECT,
                VerificationReason.CANDIDATE_OUT_OF_SCOPE
        );

        assertThat(projector.project(input, rejected)).isEqualTo(rejected);
        assertThat(projector.project(input, outOfScope))
                .isEqualTo(outOfScope);
    }

    @Test
    void changesOnlyFindingVerifyFingerprint() {
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.FINDING_VERIFY
        )).contains(PushSemanticDeterministicVerificationProjector.VERSION)
                .isNotEqualTo(PushSemanticOutputValidator.VERSION);
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        )).isEqualTo(PushSemanticOutputValidator.VERSION);
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.REMEDIATION_PLAN
        )).isEqualTo(PushSemanticOutputValidator.VERSION);
    }

    private static void assertAccepted(Object output) {
        assertThat(output).isEqualTo(new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.ACCEPT,
                VerificationReason.EVIDENCE_SUPPORTS_RULE
        ));
    }

    private static FindingVerifyOutput rejected() {
        return new FindingVerifyOutput(
                "finding-verify-v1",
                "candidate-1",
                ItemResultStatus.COMPLETED,
                VerificationDecision.REJECT,
                VerificationReason.EVIDENCE_DOES_NOT_SUPPORT_RULE
        );
    }

    private static EvidenceSpan span(
            SemanticContentField field,
            String source,
            int start,
            int end
    ) {
        String excerpt = source.substring(start, end);
        return new EvidenceSpan(
                field,
                source.codePointCount(0, start),
                source.codePointCount(0, end),
                excerpt
        );
    }

    private static SemanticContentItem item(
            String title,
            String description,
            List<String> deterministicSignals
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "ru-RU",
                "PROMO",
                "android-v1",
                title,
                description,
                deterministicSignals
        );
    }
}
