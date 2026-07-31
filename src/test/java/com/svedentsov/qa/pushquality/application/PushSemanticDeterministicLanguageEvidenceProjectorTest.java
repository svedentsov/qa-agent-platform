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

class PushSemanticDeterministicLanguageEvidenceProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicLanguageEvidenceProjector
            projector =
            new PushSemanticDeterministicLanguageEvidenceProjector();

    @Test
    void canonicalizesOneModelSelectedSignalToUniqueTrustedHint() {
        SemanticContentItem item = item(
                "Для темы сделайте это сегодня",
                "Продолжение находится в приложении"
        );
        EvidenceSpan broad = span(item.title());
        LanguageDimensionSignal selected = new LanguageDimensionSignal(
                LanguageDimension.AMBIGUITY,
                2,
                LanguageRuleCode.AMBIGUOUS_MESSAGE,
                broad,
                RationaleCode.AMBIGUOUS_MEANING
        );

        LanguageRelationOutput projected = project(
                item,
                List.of(selected)
        );

        assertThat(projected.results().getFirst().signals())
                .singleElement()
                .satisfies(signal -> {
                    assertThat(signal.dimension())
                            .isEqualTo(LanguageDimension.CLARITY);
                    assertThat(signal.ordinalValue()).isEqualTo(2);
                    assertThat(signal.ruleCode())
                            .isEqualTo(LanguageRuleCode.UNCLEAR_MESSAGE);
                    assertThat(signal.rationaleCode()).isEqualTo(
                            RationaleCode.LOCAL_LANGUAGE_DEFECT
                    );
                    assertThat(signal.evidence().excerpt())
                            .isEqualTo("сделайте это");
                });
    }

    @Test
    void leavesAmbiguousModelSelectionsUntouched() {
        SemanticContentItem item = item(
                "Для темы сделайте это сегодня",
                "Продолжение находится в приложении"
        );
        EvidenceSpan broad = span(item.title());
        List<LanguageDimensionSignal> selected = List.of(
                new LanguageDimensionSignal(
                        LanguageDimension.AMBIGUITY,
                        1,
                        LanguageRuleCode.AMBIGUOUS_MESSAGE,
                        broad,
                        RationaleCode.AMBIGUOUS_MEANING
                ),
                new LanguageDimensionSignal(
                        LanguageDimension.LANGUAGE_NATURALNESS,
                        1,
                        LanguageRuleCode.UNNATURAL_LANGUAGE,
                        broad,
                        RationaleCode.LOCAL_LANGUAGE_DEFECT
                )
        );

        assertThat(project(item, selected).results()
                .getFirst().signals()).containsExactlyElementsOf(selected);
    }

    @Test
    void canonicalizesExplicitTemporalContradictionHint() {
        SemanticContentItem item = item(
                "Событие уже началось",
                "Программа начнётся завтра"
        );
        LanguageDimensionSignal selected = new LanguageDimensionSignal(
                LanguageDimension.AMBIGUITY,
                1,
                LanguageRuleCode.AMBIGUOUS_MESSAGE,
                span(
                        SemanticContentField.DESCRIPTION,
                        item.description()
                ),
                RationaleCode.AMBIGUOUS_MEANING
        );

        assertThat(project(item, List.of(selected)).results()
                .getFirst().signals()).singleElement().satisfies(signal -> {
                    assertThat(signal.dimension()).isEqualTo(
                            LanguageDimension.TITLE_BODY_CONSISTENCY
                    );
                    assertThat(signal.ruleCode()).isEqualTo(
                            LanguageRuleCode.TITLE_BODY_CONTRADICTION
                    );
                    assertThat(signal.evidence().excerpt())
                            .isEqualTo("начнётся завтра");
                });
    }

    @Test
    void neverCreatesSignalAndChangesOnlyLanguageFingerprint() {
        SemanticContentItem item = item(
                "Для темы сделайте это сегодня",
                "Продолжение находится в приложении"
        );

        assertThat(project(item, List.of()).results().getFirst().signals())
                .isEmpty();
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.LANGUAGE_RELATION_EVALUATE
        )).contains(
                PushSemanticDeterministicLanguageEvidenceProjector.VERSION
        ).isNotEqualTo(PushSemanticOutputValidator.VERSION);
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.TONE_SAFETY_CLASSIFY
        )).isEqualTo(PushSemanticOutputValidator.VERSION);
    }

    private LanguageRelationOutput project(
            SemanticContentItem item,
            List<LanguageDimensionSignal> signals
    ) {
        ItemResultStatus status = signals.isEmpty()
                ? ItemResultStatus.NO_FINDINGS
                : ItemResultStatus.COMPLETED;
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
                                status,
                                signals,
                                null
                        ))
                )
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
                PushSemanticDeterministicSignalEnricher.enrich(
                        List.of(),
                        "ru-RU",
                        title,
                        description
                )
        );
    }

    private static EvidenceSpan span(String value) {
        return span(SemanticContentField.TITLE, value);
    }

    private static EvidenceSpan span(
            SemanticContentField field,
            String value
    ) {
        return new EvidenceSpan(
                field,
                0,
                value.codePointCount(0, value.length()),
                value
        );
    }
}
