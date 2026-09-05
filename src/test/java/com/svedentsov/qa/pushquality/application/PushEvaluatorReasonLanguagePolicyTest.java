package com.svedentsov.qa.pushquality.application;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PushEvaluatorReasonLanguagePolicyTest {

    @Test
    void collapsesLineBreaksBeforeTheReasonEntersThePersistedEnvelope() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Первая строка.\n  Вторая строка."
        )).isEqualTo("Первая строка. Вторая строка.");
    }

    @Test
    void translatesModelTechnicalVocabularyWithoutChangingLiteralNames() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "После исключения general claims score=1; emoji и FOMO отсутствуют. "
                + "Title и description сверены; product catalog указан; "
                + "exact quote сохранена; LLM не использовалась. Название "
                + "Epica и ссылка "
                + "https://example.com сохранены."
        )).isEqualTo(
            "После исключения общие утверждения оценка=1; эмодзи и "
                + "страх упущенной выгоды отсутствуют. заголовок и описание "
                + "сверены; каталог товаров указан; дословная цитата "
                + "сохранена; модель не использовалась. Название Epica и ссылка "
                + "https://example.com сохранены."
        );
    }

    @Test
    void keepsRussianLanguageValidationAfterNormalization() {
        assertThat(PushEvaluatorReasonLanguagePolicy.isRussian(
            PushEvaluatorReasonLanguagePolicy.normalize(
                "Наблюдаемых единиц нет, поэтому score=1."
            )
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.isRussian(
            PushEvaluatorReasonLanguagePolicy.normalize("Mostly compliant.")
        )).isFalse();
    }

    @Test
    void capitalizesAKnownTechnicalTermTranslatedAtSentenceStart() {
        String normalized = PushEvaluatorReasonLanguagePolicy.normalize(
            "title содержит товар «Завтрак» (0,5); description содержит "
                + "маркер доставки «Доставка от 15 минут» (0,75); "
                + "максимум 0,75"
        );

        assertThat(normalized).isEqualTo(
            "Заголовок содержит товар «Завтрак» (0,5); описание содержит "
                + "маркер доставки «Доставка от 15 минут» (0,75); "
                + "максимум 0,75."
        );
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            normalized
        )).isTrue();
    }

    @Test
    void doesNotCapitalizeAMidSentenceTechnicalTranslation() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Название Epica и title сверены"
        )).isEqualTo("Название Epica и заголовок сверены.");
    }

    @Test
    void preservesRussianCasesWhenTranslatingTechnicalFieldNames() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "В title и description встречаются только безалкогольные "
                + "напитки. Цитата взята из description"
        )).isEqualTo(
            "В заголовке и описании встречаются только безалкогольные "
                + "напитки. Цитата взята из описания."
        );
    }

    @Test
    void inflectsScoreAfterAPrepositionAndCapitalizesANewSentence() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Сообщение соответствует границе со score 0. Score=1."
        )).isEqualTo(
            "Сообщение соответствует границе с оценкой 0. Оценка=1."
        );
    }

    @Test
    void requiresRussianToDominateInsteadOfAcceptingTwoCyrillicWords() {
        assertThat(PushEvaluatorReasonLanguagePolicy.isRussian(
            "The remaining sentence is grammatically complete, поэтому оценка is one."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isRussian(
            "Названия Epica и Nescafe перечислены как товары, поэтому отклонений нет."
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.isRussian(
            "Условия описаны по ссылке https://example.com/promo, отклонений нет."
        )).isTrue();
    }

    @Test
    void rejectsTwoWordLabelsButAcceptsACompleteThreeWordExplanation() {
        assertThat(PushEvaluatorReasonLanguagePolicy
            .hasMinimumExplanationLength("Повтор доминирует"))
            .isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy
            .hasMinimumExplanationLength("Повтор слов доминирует"))
            .isTrue();
    }

    @Test
    void requiresUppercaseRussianSentenceStartAndTerminalPunctuation() {
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "Нарушений в текущем сообщении не обнаружено."
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "нарушений в текущем сообщении не обнаружено."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "Нарушений в текущем сообщении не обнаружено"
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "«нет добавленного сахара» помогает пользователю сделать выбор."
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "O=1, G=1, L=1, S=1. Нарушений русского языка нет."
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            "Результат подтверждён наблюдаемым фрагментом!»"
        )).isTrue();
    }

    @Test
    void canonicalizesMissingTerminalPunctuationWithoutChangingMeaning() {
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Ключевая информация расположена в начале сообщения"
        )).isEqualTo(
            "Ключевая информация расположена в начале сообщения."
        );
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Нарушений в сообщении не обнаружено!"
        )).isEqualTo("Нарушений в сообщении не обнаружено!");
        assertThat(PushEvaluatorReasonLanguagePolicy.normalize(
            "Результат подтверждён наблюдаемым фрагментом»"
        )).isEqualTo("Результат подтверждён наблюдаемым фрагментом».");
    }

    @Test
    void canonicalizesLowercaseRussianSentenceStartWithoutChangingMeaning() {
        String normalized = PushEvaluatorReasonLanguagePolicy.normalize(
            "нет повторов значимых слов"
        );

        assertThat(normalized).isEqualTo("Нет повторов значимых слов.");
        assertThat(PushEvaluatorReasonLanguagePolicy.hasSentenceForm(
            normalized
        )).isTrue();
    }

    @Test
    void rejectsBoilerplateThatDoesNotExplainTheScore() {
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "Наблюдаемые признаки соответствуют критерию."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "Оценка объяснена на русском языке по наблюдаемому критерию."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "заголовок, описание, сегмент, справочник, контекст, оценка, "
                + "среднее, поле, цитата"
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "«Сезон ягод»: наблюдаемое отклонение максимально; оценка 0."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "«Ужин на одного»: наблюдаемого отклонения этой метрики нет; "
                + "оценка 1."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "«Два хвоста»: соответствие частичное; расчётная оценка 0,67, "
                + "без округления к фиксированной ступени."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "Фрагмент «Сезон ягод»: содержит максимальное наблюдаемое "
                + "отклонение; оценка 0."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "«Сезон ягод»: ни одна релевантная единица проверки «Польза для "
                + "пользователя» не соответствует критерию; оценка 0."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "«Сезон ягод»: часть релевантных единиц проверки «Польза для "
                + "пользователя» соответствует критерию; расчётная оценка "
                + "0,67."
        )).isFalse();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "Релевантных единиц нет, поэтому оценка равна 1."
        )).isTrue();
        assertThat(PushEvaluatorReasonLanguagePolicy.isUseful(
            "Заголовок задаёт тему новинок, а описание перечисляет товары; "
                + "обе единицы соответствуют, оценка 1."
        )).isTrue();
    }
}
