package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Objects;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.emojiCount;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.emojiPlacement;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.emojiReference;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.emojiSpacing;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.flagEmoji;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableEmojiRuleEvaluator.KEYCAP_DIGIT;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.canonicalReferences;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.evaluatorScopedReferenceItem;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.prohibitedReference;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.prohibitedReferences;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.replacementReferences;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableReferenceRuleEvaluator.unquotedReferences;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.absence;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.absenceFraction;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.darkstore;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.descriptionLength;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.discountCta;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.discountPlacement;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.exclamation;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.money;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.numberStyle;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.ownBrandNaming;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.positioning;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.punctuationSpacing;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.relativeLength;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.titleLength;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.titlePrefix;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.typographicQuotes;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.wordRepetition;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.AGE_MARKER;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.BAD_DASH;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.BAD_ORDINAL;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.COURIER_FORBIDDEN;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.DIGIT_PERCENT;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.HOLIDAY;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.IMPOLITE_YOU;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.LARGE_DIGIT;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.LARGE_WORD;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.QUESTION_MARK;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.RAW_EXTERNAL_LINK;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.SMALL_DIGIT;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.SMALL_WORD;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.SPELLED_PERCENT;
import static com.svedentsov.qa.pushquality.application.deterministic.PushConfigurableTextRuleEvaluator.SUPERLATIVE;

/** Executes immutable deterministic evaluator versions without a provider call. */
@Component
public final class PushConfigurableEvaluatorDeterministicEngine {

    public PushConfigurableEvaluatorDeterministicEngine() {}

    public ConfigurableEvaluatorScoreOutput evaluate(
        ConfigurableEvaluatorTaskInput input
    ) {
        ConfigurableEvaluatorTaskInput task = Objects.requireNonNull(
            input,
            "input"
        );
        if (task.runtimeConfiguration().mechanism()
            != ExecutionMechanism.DETERMINISTIC) {
            throw new IllegalArgumentException(
                "Deterministic evaluator engine received an LLM task"
            );
        }
        DeterministicConfiguration configuration = Objects.requireNonNull(
            task.runtimeConfiguration().deterministicConfiguration(),
            "deterministicConfiguration"
        );
        List<ConfigurableEvaluatorScoreResult> results = task.items().stream()
            .map(item -> result(
                evaluatorScopedReferenceItem(
                    item,
                    task.runtimeConfiguration()
                ),
                configuration
            ))
            .toList();
        if (results.stream().anyMatch(result ->
            !task.runtimeConfiguration().output().scoreScale()
                .permits(result.score()))) {
            throw new IllegalStateException(
                "Deterministic result is outside the immutable score scale"
            );
        }
        return new ConfigurableEvaluatorScoreOutput(
            task.runtimeConfiguration().output().schemaVersion(),
            task.evaluatorGroup(),
            task.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreResult result(
        ConfigurableEvaluatorItem item,
        DeterministicConfiguration configuration
    ) {
        PushDeterministicDecision decision = switch (configuration.algorithm()) {
            case AGE_MARKER_ABSENT -> absence(
                item.content(),
                AGE_MARKER,
                "Возрастная маркировка найдена в тексте.",
                "Возрастная маркировка в тексте отсутствует."
            );
            case MAX_EMOJI_COUNT -> emojiCount(
                item.content(),
                configuration.requiredParameter("maximum")
            );
            case EMOJI_SPACING -> emojiSpacing(item.content());
            case EMOJI_PLACEMENT -> emojiPlacement(item.content());
            case FLAG_EMOJI_ABSENT -> flagEmoji(item.content());
            case KEYCAP_DIGIT_ABSENT -> absence(
                item.content(),
                KEYCAP_DIGIT,
                "Найдена клавишная цифра в формате эмодзи.",
                "Клавишные цифры в формате эмодзи отсутствуют."
            );
            case QUESTION_MARK_ABSENT -> absence(
                item.content(),
                QUESTION_MARK,
                "В тексте найден вопросительный знак.",
                "Вопросительный знак в тексте отсутствует."
            );
            case RAW_EXTERNAL_LINK_ABSENT -> absence(
                item.content(),
                RAW_EXTERNAL_LINK,
                "В тексте найдена внешняя ссылка.",
                "Внешняя ссылка в тексте отсутствует."
            );
            case DESCRIPTION_NOT_SHORTER_THAN_TITLE -> relativeLength(
                item.content()
            );
            case TITLE_CODE_POINT_LIMIT -> titleLength(
                item.content(),
                configuration.requiredParameter("plainLimit"),
                configuration.requiredParameter("emojiLimit")
            );
            case DESCRIPTION_CODE_POINT_LINEAR_LIMIT -> descriptionLength(
                item.content(),
                configuration.requiredParameter("fullScoreMax"),
                configuration.requiredParameter("zeroScoreMin")
            );
            case REFERENCE_CANONICAL_VALUE_FRACTION -> canonicalReferences(item);
            case REFERENCE_UNQUOTED_MENTION_FRACTION -> unquotedReferences(item);
            case DISCOUNT_CTA_FRACTION -> discountCta(item.content());
            case DISCOUNT_DIGIT_FRACTION -> numberStyle(
                item.content(), SPELLED_PERCENT, DIGIT_PERCENT
            );
            case DISCOUNT_TITLE_FRACTION -> discountPlacement(item.content());
            case REFERENCE_REPLACEMENT_FRACTION -> replacementReferences(item);
            case EMOJI_REFERENCE_COMPATIBILITY_FRACTION -> emojiReference(
                item,
                PushConfigurableReferenceRuleEvaluator::approvedReference,
                "Совместимость эмодзи"
            );
            case EMOJI_REFERENCE_PROHIBITION_FRACTION -> emojiReference(
                item,
                reference -> !prohibitedReference(reference),
                "Запрещённые классы эмодзи"
            );
            case EXCLAMATION_CONTEXT_FRACTION -> exclamation(item.content());
            case HOLIDAY_DIRECT_MENTION_FRACTION -> absenceFraction(
                item.content(), HOLIDAY, "Прямые упоминания праздников"
            );
            case SMALL_NUMBER_WORD_FRACTION -> numberStyle(
                item.content(), SMALL_DIGIT, SMALL_WORD
            );
            case LARGE_NUMBER_DIGIT_FRACTION -> numberStyle(
                item.content(), LARGE_WORD, LARGE_DIGIT
            );
            case OWN_BRAND_NAMING_FRACTION -> ownBrandNaming(item.content());
            case TITLE_PREFIX_STOP_WORD_FRACTION -> titlePrefix(item.content());
            case POLITE_SECOND_PERSON_FRACTION -> absenceFraction(
                item.content(), IMPOLITE_YOU, "Неформальные обращения"
            );
            case REFERENCE_PROHIBITION_FRACTION -> prohibitedReferences(item);
            case SUPERLATIVE_SUPPORT_FRACTION -> absenceFraction(
                item.content(), SUPERLATIVE, "Неподтверждённые превосходные формы"
            );
            case WORD_REPETITION_FRACTION -> wordRepetition(item.content());
            case POSITIONING_DELIVERY_FRACTION -> positioning(item.content());
            case COURIER_NAMING_FRACTION -> absenceFraction(
                item.content(), COURIER_FORBIDDEN, "Запрещённые формы названия курьеров"
            );
            case DARKSTORE_TERMINOLOGY_FRACTION -> darkstore(item.content());
            case TYPOGRAPHIC_QUOTES_FRACTION -> typographicQuotes(item.content());
            case PUNCTUATION_SPACING_FRACTION -> punctuationSpacing(item.content());
            case DASH_HYPHEN_FRACTION -> absenceFraction(
                item.content(), BAD_DASH, "Ошибочные дефисы и тире"
            );
            case ORDINAL_NUMBER_FORMAT_FRACTION -> absenceFraction(
                item.content(), BAD_ORDINAL, "Ошибочно записанные порядковые числительные"
            );
            case MONEY_FORMAT_FRACTION -> money(item.content());
        };
        return new ConfigurableEvaluatorScoreResult(
            item.itemRef(),
            item.contentHash(),
            item.ruleCode(),
            decision.score(),
            decision.reason(),
            decision.evidence()
        );
    }

}
