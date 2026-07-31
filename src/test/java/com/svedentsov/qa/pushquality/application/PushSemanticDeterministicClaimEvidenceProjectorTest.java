package com.svedentsov.qa.pushquality.application;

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
        .RationaleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicClaimEvidenceProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicClaimEvidenceProjector projector =
            new PushSemanticDeterministicClaimEvidenceProjector();

    @Test
    void canonicalizesOnlyUniqueModelSelectedClaimGrounding() {
        SemanticContentItem item = item(
                "Скидка 15% завтра · откройте приложение",
                "Подробности доступны в каталоге"
        );
        ClaimCandidate broad = candidate(
                ClaimType.DISCOUNT,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        17,
                        "Скидка 15% завтра"
                ),
                "15 %"
        );

        ClaimExtractOutput projected = project(item, List.of(broad));

        assertThat(projected.results().getFirst().claimCandidates())
                .containsExactly(candidate(
                        ClaimType.DISCOUNT,
                        new EvidenceSpan(
                                SemanticContentField.TITLE,
                                0,
                                10,
                                "Скидка 15%"
                        ),
                        "15%"
                ));
    }

    @Test
    void leavesAmbiguousAndUnsupportedSelectionsUntouched() {
        SemanticContentItem multiple = item(
                "Скидка 10% и скидка 20%",
                "Подробности доступны"
        );
        ClaimCandidate selected = candidate(
                ClaimType.DISCOUNT,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        12,
                        "Скидка 10% и"
                ),
                "10 %"
        );
        assertThat(project(multiple, List.of(selected)).results()
                .getFirst().claimCandidates()).containsExactly(selected);

        SemanticContentItem discount = item(
                "Скидка 10%",
                "Подробности доступны"
        );
        ClaimCandidate unsupported = candidate(
                ClaimType.PRICE,
                selected.evidence(),
                "10%"
        );
        assertThat(project(discount, List.of(unsupported)).results()
                .getFirst().claimCandidates()).containsExactly(unsupported);
    }

    @Test
    void neverCreatesCandidateForServerHint() {
        SemanticContentItem item = item(
                "Бесплатная доставка завтра",
                "Подробности доступны"
        );
        ClaimExtractOutput output = new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        item.itemRef(),
                        item.contentHash(),
                        ItemResultStatus.NO_FINDINGS,
                        List.of(),
                        null
                ))
        );

        ClaimExtractOutput projected = (ClaimExtractOutput)
                projector.project(
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item)
                        ),
                        output
                );

        assertThat(projected).isEqualTo(output);
    }

    @Test
    void addsClaimFingerprintWithoutChangingUnrelatedTasks() {
        String claimVersion = PushSemanticOutputValidator
                .fingerprintVersion(SemanticTaskType.CLAIM_EXTRACT);

        assertThat(claimVersion)
                .contains(
                        PushSemanticDeterministicClaimEvidenceScanner.VERSION,
                        PushSemanticDeterministicClaimEvidenceProjector.VERSION
                )
                .isNotEqualTo(PushSemanticOutputValidator.VERSION);
        assertThat(List.of(
                SemanticTaskType.TONE_SAFETY_CLASSIFY,
                SemanticTaskType.REMEDIATION_PLAN
        )).allSatisfy(taskType -> assertThat(
                PushSemanticOutputValidator.fingerprintVersion(taskType)
        ).isEqualTo(PushSemanticOutputValidator.VERSION));
    }

    private ClaimExtractOutput project(
            SemanticContentItem item,
            List<ClaimCandidate> candidates
    ) {
        return (ClaimExtractOutput) projector.project(
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                new ClaimExtractOutput(
                        "claim-extract-v1",
                        List.of(new ClaimItemResult(
                                item.itemRef(),
                                item.contentHash(),
                                ItemResultStatus.COMPLETED,
                                candidates,
                                null
                        ))
                )
        );
    }

    private static ClaimCandidate candidate(
            ClaimType type,
            EvidenceSpan evidence,
            String literal
    ) {
        return new ClaimCandidate(
                type,
                evidence,
                literal,
                RationaleCode.EXPLICIT_LITERAL
        );
    }

    private static SemanticContentItem item(
            String title,
            String description
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "ru-RU",
                "PROMO",
                "android-v1",
                title,
                description,
                List.of()
        );
    }
}
