package com.svedentsov.qa.pushquality.application;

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

class PushSemanticDeterministicLanguageSignalProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicLanguageSignalProjector projector =
            new PushSemanticDeterministicLanguageSignalProjector();

    @Test
    void canonicalizesOnlyTaxonomyForExactTrustedContradictionEvidence() {
        SemanticContentItem item = contradictionItem();
        LanguageDimensionSignal modelSignal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                2,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        12,
                        27,
                        "начнётся завтра"
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        LanguageRelationOutput projected = project(item, modelSignal);

        assertThat(projected.results().getFirst().signals())
                .containsExactly(new LanguageDimensionSignal(
                        LanguageDimension.TITLE_BODY_CONSISTENCY,
                        2,
                        LanguageRuleCode.TITLE_BODY_CONTRADICTION,
                        modelSignal.evidence(),
                        RationaleCode.TITLE_BODY_RELATION
                ));
    }

    @Test
    void leavesUnmatchedEvidenceAndItemsWithoutSignalsUnchanged() {
        SemanticContentItem item = contradictionItem();
        LanguageDimensionSignal unmatched = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                1,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.TITLE,
                        0,
                        11,
                        "Мероприятие"
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        assertThat(project(item, unmatched).results().getFirst().signals())
                .containsExactly(unmatched);

        SemanticContentItem withoutSignal = new SemanticContentItem(
                item.itemRef(),
                item.contentHash(),
                item.locale(),
                item.campaignType(),
                item.platformProfileVersion(),
                item.title(),
                item.description(),
                List.of()
        );
        assertThat(project(withoutSignal, unmatched)
                .results().getFirst().signals()).containsExactly(unmatched);
    }

    private LanguageRelationOutput project(
            SemanticContentItem item,
            LanguageDimensionSignal signal
    ) {
        return (LanguageRelationOutput) projector.project(
                new ContentTaskInput(
                        SemanticTaskType.LANGUAGE_RELATION_EVALUATE,
                        List.of(item)
                ),
                new LanguageRelationOutput(
                        "language-relation-v1",
                        List.of(new LanguageItemResult(
                                item.itemRef(),
                                item.contentHash(),
                                ItemResultStatus.COMPLETED,
                                List.of(signal),
                                null
                        ))
                )
        );
    }

    private static SemanticContentItem contradictionItem() {
        return new SemanticContentItem(
                "item-1",
                HASH,
                "ru-RU",
                "PROMO",
                "android-v1",
                "Мероприятие уже началось",
                "Мероприятие начнётся завтра.",
                List.of(PushSemanticDeterministicSignalEnricher
                        .EXPLICIT_TEMPORAL_CONTRADICTION)
        );
    }
}
