package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application
        .PushEvidenceGroundingValidator.GroundedOutput;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.GroundedInitialStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticInitialResultValidator.ValidatedInitialStages;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .GroundedVerificationStage;
import com.svedentsov.qa.pushquality.application
        .PushRowSemanticVerificationResultValidator
        .ValidatedVerificationStages;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.AcceptedCandidate;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.ReductionDecision;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.ReductionPolicy;
import com.svedentsov.qa.pushquality.application
        .PushSemanticResultReducer.RejectionReason;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts
        .Severity;
import com.svedentsov.qa.pushquality.domain.PushSemanticDecisionContracts
        .GatingMode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvidenceSpan;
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
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .LanguageVerificationCandidate;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushRowSemanticReductionServiceTest {

    @Test
    void appliesBackendPolicyOncePerVerifiedCandidate() {
        var first = candidate("1".repeat(64), 1);
        var second = candidate("2".repeat(64), 2);
        ValidatedInitialStages initial =
                mock(ValidatedInitialStages.class);
        ValidatedVerificationStages verification =
                mock(ValidatedVerificationStages.class);
        GroundedOutput source = mock(GroundedOutput.class);
        GroundedOutput firstVerified = mock(GroundedOutput.class);
        GroundedOutput secondVerified = mock(GroundedOutput.class);
        GroundedInitialStage initialStage =
                mock(GroundedInitialStage.class);
        GroundedVerificationStage firstStage =
                mock(GroundedVerificationStage.class);
        GroundedVerificationStage secondStage =
                mock(GroundedVerificationStage.class);
        when(initial.require(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).thenReturn(initialStage);
        when(initialStage.grounded()).thenReturn(source);
        when(verification.require(first.candidateRef()))
                .thenReturn(firstStage);
        when(verification.require(second.candidateRef()))
                .thenReturn(secondStage);
        when(firstStage.grounded()).thenReturn(firstVerified);
        when(secondStage.grounded()).thenReturn(secondVerified);

        PushSemanticReductionPolicyRegistry policies =
                new PushSemanticReductionPolicyRegistry();
        PushSemanticResultReducer reducer =
                mock(PushSemanticResultReducer.class);
        AcceptedCandidate accepted = mock(AcceptedCandidate.class);
        ReductionPolicy firstPolicy = policies.require(
                first,
                GatingMode.ADVISORY_ONLY
        );
        ReductionPolicy secondPolicy = policies.require(
                second,
                GatingMode.ADVISORY_ONLY
        );
        when(reducer.reduce(
                same(source),
                same(firstVerified),
                same(first),
                org.mockito.ArgumentMatchers.eq(firstPolicy)
        )).thenReturn(new ReductionDecision(
                true,
                accepted,
                null
        ));
        when(reducer.reduce(
                same(source),
                same(secondVerified),
                same(second),
                org.mockito.ArgumentMatchers.eq(secondPolicy)
        )).thenReturn(new ReductionDecision(
                false,
                null,
                RejectionReason.VERIFIER_REJECTED
        ));
        var service = new PushRowSemanticReductionService(
                reducer,
                policies
        );

        var result = service.reduce(
                initial,
                verification,
                List.of(first, second),
                GatingMode.ADVISORY_ONLY
        );

        assertThat(result.accepted()).containsExactly(accepted);
        assertThat(result.rejected())
                .containsExactly(new PushRowSemanticReductionService
                        .RejectedCandidate(
                        second.candidateRef(),
                        RejectionReason.VERIFIER_REJECTED
                ));
        assertThat(firstPolicy.severity()).isEqualTo(Severity.MEDIUM);
        assertThat(secondPolicy.severity()).isEqualTo(Severity.HIGH);
        assertThat(firstPolicy.referenceEvidenceAvailable()).isFalse();
        assertThat(firstPolicy.gatingMode())
                .isEqualTo(GatingMode.ADVISORY_ONLY);
        assertThat(firstPolicy.findingRef())
                .isEqualTo("semantic:" + first.candidateRef());
        assertThat(result.toString()).contains("findings=[REDACTED]");
        verify(reducer).reduce(
                source,
                firstVerified,
                first,
                firstPolicy
        );
        verify(reducer).reduce(
                source,
                secondVerified,
                second,
                secondPolicy
        );
    }

    private static LanguageVerificationCandidate candidate(
            String candidateRef,
            int ordinalValue
    ) {
        return new LanguageVerificationCandidate(
                candidateRef,
                "row-1",
                "3".repeat(64),
                new LanguageDimensionSignal(
                        LanguageDimension.CLARITY,
                        ordinalValue,
                        LanguageRuleCode.UNCLEAR_MESSAGE,
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                5,
                                "title"
                        ),
                        RationaleCode.LOCAL_LANGUAGE_DEFECT
                )
        );
    }
}
