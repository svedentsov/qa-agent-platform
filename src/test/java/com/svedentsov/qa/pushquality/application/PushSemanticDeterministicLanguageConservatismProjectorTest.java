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
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleCode;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorRuleGroup;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
        .EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ContentTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
        .SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .FailureAction;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .RuntimeConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PushSemanticDeterministicLanguageConservatismProjectorTest {

    private static final String HASH = "a".repeat(64);
    private final PushSemanticDeterministicLanguageConservatismProjector
            projector =
            new PushSemanticDeterministicLanguageConservatismProjector();

    @Test
    void contributesVersionToConfigurableEvaluatorFingerprint() {
        assertThat(PushSemanticOutputValidator.fingerprintVersion(
                SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
        )).contains(
                PushSemanticDeterministicLanguageConservatismProjector.VERSION
        );
    }

    @Test
    void removesUnnaturalFindingGroundedOnlyToDecomposedUnicodeWord() {
        String word = "\u0435\u0308\u043b\u043a\u0438";
        SemanticContentItem item = item(
                "\u0418\u0434\u0435\u0438 \u0434\u043b\u044f \u0432\u0435\u0447\u0435\u0440\u0430",
                word
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                1,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        word.codePointCount(0, word.length()),
                        word
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        LanguageItemResult result = project(item, signal);

        assertThat(result.status()).isEqualTo(ItemResultStatus.NO_FINDINGS);
        assertThat(result.signals()).isEmpty();
        assertThat(result.abstainReason()).isNull();
    }

    @Test
    void keepsOrdinaryUnnaturalLanguageEvidence() {
        String word = "\u043e\u0448\u044b\u0431\u043a\u0430";
        SemanticContentItem item = item("\u0422\u0435\u043a\u0441\u0442", word);
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                2,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        word.codePointCount(0, word.length()),
                        word
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        assertThat(project(item, signal).signals()).containsExactly(signal);
    }

    @Test
    void inspectsOriginalSourceWhenEvidenceExcerptWasNfcCanonicalized() {
        String source = "\u0435\u0308\u043b\u043a\u0438";
        SemanticContentItem item = item(
                "\u0418\u0434\u0435\u0438",
                source
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.LANGUAGE_NATURALNESS,
                1,
                LanguageRuleCode.UNNATURAL_LANGUAGE,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        4,
                        "\u0451\u043b\u043a"
                ),
                RationaleCode.LOCAL_LANGUAGE_DEFECT
        );

        assertThat(project(item, signal).status())
                .isEqualTo(ItemResultStatus.NO_FINDINGS);
    }

    @Test
    void removesRedundancyGroundedOnlyToLeadThatBodyThenExpands() {
        String lead = "\u041f\u043e\u0434\u0431\u043e\u0440\u043a\u0430 \u0433\u043e\u0442\u043e\u0432\u0430";
        SemanticContentItem item = item(
                lead + " \u00b7 \u043f\u0440\u0438\u043c\u0435\u0440 556",
                lead + ": \u0432 \u043d\u0435\u0439 \u0441\u043e\u0431\u0440\u0430\u043d\u044b \u043d\u043e\u0432\u044b\u0435 \u043c\u0430\u0442\u0435\u0440\u0438\u0430\u043b\u044b."
        );
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.TITLE_BODY_COMPLEMENTARITY,
                1,
                LanguageRuleCode.TITLE_BODY_REDUNDANCY,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        lead.codePointCount(0, lead.length()),
                        lead
                ),
                RationaleCode.TITLE_BODY_RELATION
        );

        assertThat(project(item, signal).status())
                .isEqualTo(ItemResultStatus.NO_FINDINGS);
    }

    @Test
    void keepsRedundancyWhenBodyDoesNotExpandTheSharedProposition() {
        String text = "\u041f\u043e\u0434\u0431\u043e\u0440\u043a\u0430 \u0433\u043e\u0442\u043e\u0432\u0430";
        SemanticContentItem item = item(text, text);
        LanguageDimensionSignal signal = new LanguageDimensionSignal(
                LanguageDimension.TITLE_BODY_COMPLEMENTARITY,
                2,
                LanguageRuleCode.TITLE_BODY_REDUNDANCY,
                new EvidenceSpan(
                        SemanticContentField.DESCRIPTION,
                        0,
                        text.codePointCount(0, text.length()),
                        text
                ),
                RationaleCode.TITLE_BODY_RELATION
        );

        assertThat(project(item, signal).signals()).containsExactly(signal);
    }

    @Test
    void projectsAnIdenticalLanguageCorrectionToNoProvenDefect() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Овощи на плиту",
                        "Томаты, огурцы и зелень для ужина дома"
                ),
                new BigDecimal("0.70"),
                "Слово «Томаты» написано неверно; нормативно «Томаты».",
                "Томаты"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFieldInitialLowercasingWrittenWithLowHighQuotes() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Овощи к ужину",
                        "Томаты, огурцы и зелень для салата"
                ),
                new BigDecimal("0.65"),
                "В слове „Томаты“ допущена буквенная ошибка; "
                        + "нормативное написание — „томаты“.",
                "Томаты, огурцы и зелень для салата"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFalseNeuterGenderClaimForCoffee() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Бодрое начало дня",
                        "Растворимый кофе к завтраку"
                ),
                new BigDecimal("0.55"),
                "Прилагательное «Растворимый» якобы не согласуется с "
                        + "существительным «кофе» среднего рода; "
                        + "предлагается замена «Растворимое кофе».",
                "Растворимый кофе к завтраку"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
        assertThat(result.reason()).contains("не подтверждён");
    }

    @Test
    void projectsAFalseNominativeClaimAgainstExistingGenitive() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item(
                        "Идеальный перекус",
                        "Сыр и колбаса для сочного бутерброда"
                ),
                new BigDecimal("0.75"),
                "Слово «сочного» неверно: требуется форма "
                        + "именительного падежа «сочный».",
                "сочного"
        );

        assertThat(result.score()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(result.evidence()).isEmpty();
    }

    @Test
    void keepsASourceBoundLanguageDefectWithDistinctCorrection() {
        ConfigurableEvaluatorScoreResult result = projectScore(
                item("Набор для два завтрака", "Добавьте продукты"),
                new BigDecimal("0.58"),
                "Фраза «для два завтрака» содержит ошибку управления; "
                        + "нормативно «для двух завтраков».",
                "для два завтрака"
        );

        assertThat(result.score()).isEqualByComparingTo("0.58");
        assertThat(result.evidence()).hasSize(1);
    }

    private LanguageItemResult project(
            SemanticContentItem item,
            LanguageDimensionSignal signal
    ) {
        var output = (LanguageRelationOutput) projector.project(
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
        return output.results().getFirst();
    }

    private static SemanticContentItem item(
            String title,
            String description
    ) {
        return new SemanticContentItem(
                "item-1",
                HASH,
                title,
                description,
                List.of()
        );
    }

    private ConfigurableEvaluatorScoreResult projectScore(
            SemanticContentItem item,
            BigDecimal score,
            String reason,
            String evidence
    ) {
        EvaluatorRuleGroup group = EvaluatorRuleGroup.valueOf("STYLE_GUIDE");
        EvaluatorRuleCode rule = EvaluatorRuleCode.of(
                "TOV_RUSSIAN_LANGUAGE_CORRECTNESS",
                group
        );
        RuntimeConfiguration runtime = new RuntimeConfiguration(
                RuntimeConfiguration.NUMERIC_VERSION,
                ExecutionMechanism.LLM,
                RuntimeConfiguration.DEFAULT_LLM.inputs(),
                RuntimeConfiguration.DEFAULT_DETERMINISTIC.output(),
                FailureAction.MARK_FAILED
        );
        ConfigurableEvaluatorTaskInput input =
                new ConfigurableEvaluatorTaskInput(
                        group,
                        "evaluator-version:test:language-conservatism",
                        List.of(new ConfigurableEvaluatorItem(
                                item.itemRef(),
                                item.contentHash(),
                                rule,
                                item,
                                PushSemanticEvidenceIndex
                                        .configurableEvaluatorWindows(item)
                        )),
                        null,
                        runtime
                );
        ConfigurableEvaluatorScoreOutput output =
                new ConfigurableEvaluatorScoreOutput(
                        "configurable-evaluator-score-v2",
                        group,
                        "evaluator-version:test:language-conservatism",
                        List.of(new ConfigurableEvaluatorScoreResult(
                                item.itemRef(),
                                item.contentHash(),
                                rule,
                                score,
                                reason,
                                List.of(new EvaluatorScoreEvidence(
                                        SemanticContentField.DESCRIPTION,
                                        evidence,
                                        1
                                ))
                        ))
                );
        return ((ConfigurableEvaluatorScoreOutput) projector.project(
                input,
                output
        )).results().getFirst();
    }
}
