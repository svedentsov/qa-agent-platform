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

class PushSemanticEvidenceCanonicalizerTest {

    private static final String HASH = "a".repeat(64);

    private final PushSemanticEvidenceCanonicalizer canonicalizer =
            new PushSemanticEvidenceCanonicalizer();

    @Test
    void derivesUnicodeCodePointCoordinatesFromUniqueNfcExcerpt() {
        SemanticContentItem item = item(
                "item-1",
                "😀 Cafe\u0301!",
                "Описание"
        );
        ClaimExtractOutput output = output(
                item,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        1,
                        "Cafe\u0301"
                )
        );

        ClaimExtractOutput canonical = (ClaimExtractOutput)
                canonicalizer.canonicalize(
                        new ContentTaskInput(
                                SemanticTaskType.CLAIM_EXTRACT,
                                List.of(item)
                        ),
                        output
                );

        assertThat(canonical.results().getFirst().claimCandidates())
                .singleElement()
                .extracting(ClaimCandidate::evidence)
                .satisfies(span -> {
                    assertThat(span.startCodePoint()).isEqualTo(2);
                    assertThat(span.endCodePoint()).isEqualTo(6);
                    assertThat(span.excerpt()).isEqualTo("Café");
                });
    }

    @Test
    void leavesMissingAndRepeatedExcerptsForFailClosedGrounding() {
        SemanticContentItem repeated = item(
                "item-repeated",
                "скидка и скидка",
                "Описание"
        );
        EvidenceSpan ambiguous = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput repeatedResult = canonicalize(
                repeated,
                output(repeated, ambiguous)
        );

        assertThat(repeatedResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(ambiguous);

        SemanticContentItem missing = item(
                "item-missing",
                "другая строка",
                "Описание"
        );
        EvidenceSpan absent = new EvidenceSpan(
                SemanticContentField.TITLE,
                1,
                2,
                "скидка"
        );
        ClaimExtractOutput missingResult = canonicalize(
                missing,
                output(missing, absent)
        );

        assertThat(missingResult.results().getFirst()
                .claimCandidates().getFirst().evidence())
                .isSameAs(absent);
    }

    private ClaimExtractOutput canonicalize(
            SemanticContentItem item,
            ClaimExtractOutput output
    ) {
        return (ClaimExtractOutput) canonicalizer.canonicalize(
                new ContentTaskInput(
                        SemanticTaskType.CLAIM_EXTRACT,
                        List.of(item)
                ),
                output
        );
    }

    private static ClaimExtractOutput output(
            SemanticContentItem item,
            EvidenceSpan evidence
    ) {
        return new ClaimExtractOutput(
                "claim-extract-v1",
                List.of(new ClaimItemResult(
                        item.itemRef(),
                        item.contentHash(),
                        ItemResultStatus.COMPLETED,
                        List.of(new ClaimCandidate(
                                ClaimType.ABSOLUTE_CLAIM,
                                evidence,
                                null,
                                RationaleCode.EXPLICIT_LITERAL
                        )),
                        null
                ))
        );
    }

    private static SemanticContentItem item(
            String itemRef,
            String title,
            String description
    ) {
        return new SemanticContentItem(
                itemRef,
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
