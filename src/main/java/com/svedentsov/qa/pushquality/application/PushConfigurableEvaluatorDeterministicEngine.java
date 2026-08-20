package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicConfiguration;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.DeterministicEvaluatorAlgorithm;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.EvaluatorScoreEvidence;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceMaterial;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import com.svedentsov.qa.pushquality.domain.PushProjectDictionaryContracts.DictionaryEntry;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Executes immutable deterministic evaluator versions without a provider
 * call. Algorithm selection and parameters come from the exact version, not
 * from evaluator codes or families.
 */
@Component
public final class PushConfigurableEvaluatorDeterministicEngine {

    private static final Pattern AGE_MARKER = Pattern.compile(
        "(?iu)(?:\\b18\\s*\\+|\\bдля\\s+взрослых\\b)"
    );
    private static final Pattern RAW_EXTERNAL_LINK = Pattern.compile(
        "(?iu)(?:https?://|www\\.)[^\\s<>]+"
    );
    private static final Pattern KEYCAP_DIGIT = Pattern.compile(
        "[0-9#*]\\uFE0F?\\u20E3"
    );
    private static final Pattern QUESTION_MARK = Pattern.compile("[?？]");
    private static final Pattern DISCOUNT = Pattern.compile(
        "(?iuU)\\bскид(?:ка|ки|ку|кой|ок|ке)\\b"
    );
    private static final Pattern DIGIT_PERCENT = Pattern.compile(
        "(?u)\\b[0-9]{1,3}\\s*%"
    );
    private static final Pattern CTA = Pattern.compile(
        "(?iu)\\b(?:закаж(?:ите|и)|куп(?:ите|и)|забер(?:ите|и)|" +
            "выбер(?:ите|и)|откройте|переходите|успейте|берите)\\b"
    );
    private static final Pattern SPELLED_PERCENT = Pattern.compile(
        "(?iu)[\\p{L}-]+\\s+процент(?:а|ов)?"
    );
    private static final Pattern SMALL_DIGIT = Pattern.compile(
        "(?<![\\p{L}\\p{N}.,\\-–—])[0-9]"
            + "(?![\\p{L}\\p{N}%]|[.,][0-9]|:[0-9]|[\\-–—][0-9])"
    );
    private static final Pattern SMALL_WORD = Pattern.compile(
        "(?iu)(?<!\\p{L})(?:ноль|один|одна|одно|два|две|три|четыре|пять|" +
            "шесть|семь|восемь|девять)(?!\\p{L})"
    );
    private static final Pattern LARGE_DIGIT = Pattern.compile(
        "(?<![\\p{L}\\p{N}])(?:[1-9][0-9]+)(?![\\p{L}\\p{N}])"
    );
    private static final Pattern LARGE_WORD = Pattern.compile(
        "(?iu)(?<!\\p{L})(?:десять|одиннадцать|двенадцать|тринадцать|" +
            "четырнадцать|пятнадцать|шестнадцать|семнадцать|" +
            "восемнадцать|девятнадцать|двадцать|тридцать|сорок|" +
            "пятьдесят|шестьдесят|семьдесят|восемьдесят|девяносто|сто)(?!\\p{L})"
    );
    private static final Pattern HOLIDAY = Pattern.compile(
        "(?iu)\\b(?:день\\s+святого\\s+валентина|8\\s+марта|" +
            "23\\s+февраля|новый\\s+год|рождество|пасха)\\b"
    );
    private static final Pattern IMPOLITE_YOU = Pattern.compile(
        "(?iu)\\b(?:ты|тебе|тебя|тобой|твой|твоя|твои|твоё|забери)\\b|\\bВы\\b"
    );
    private static final Pattern SUPERLATIVE = Pattern.compile(
        "(?iu)\\b(?:лучш(?:ий|ая|ее|ие)|сам(?:ый|ая|ое|ые)|" +
            "единственн(?:ый|ая|ое|ые)|идеальн(?:ый|ая|ое|ые)|" +
            "максимальн(?:ый|ая|ое|ые))\\b"
    );
    private static final Pattern COURIER_FORBIDDEN = Pattern.compile(
        "(?iuU)\\b(?:наш(?:и|его|ему|им|их)?\\s+курьер(?:ы|а|у|ом|ов)?|" +
            "курьер(?:ы|а|у|ом|ов)?\\s+Самоката|" +
            "курьер(?:ы)?\\s+(?:службы|сервисов\\s+доставки)\\s+Самоката|" +
            "курьер\\s+(?:в\\s+)?(?:интернет|онлайн)[- ]магазина|" +
            "курьер\\s*\\(Самокат\\))(?=$|[^\\p{L}\\p{N}])"
    );
    private static final Pattern POSITIONING = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*онлайн-магазин\\s+продуктов\\s+и\\s+товаров\\s+для\\s+дома\\b"
    );
    private static final Pattern DELIVERY_SERVICE_POSITIONING = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*сервис\\s+доставки\\s+продуктов\\b"
    );
    private static final Pattern POSITIONING_CANDIDATE = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*[^\\n.!?]*(?:онлайн[- ]?магазин|сервис|" +
            "доставк\\p{L}*|продукт\\p{L}*|товар\\p{L}*|склад\\p{L}*|" +
            "даркстор\\p{L}*)[^\\n.!?]*"
    );
    private static final Pattern DELIVERY_CLAIM = Pattern.compile(
        "(?iuU)\\bдостав(?:им|ит|ка)\\s+(?:от|за)\\s+([0-9]{1,4})\\s+минут"
    );
    private static final Pattern DARKSTORE_MENTION = Pattern.compile(
        "(?iuU)\\bдаркстор\\p{L}*\\b"
    );
    private static final Pattern TYPOGRAPHIC_QUOTE = Pattern.compile(
        "[«»„“]"
    );
    private static final Pattern STRAIGHT_QUOTE = Pattern.compile(
        "\\\"|(?<!\\p{L})'|'(?!\\p{L})"
    );
    private static final Pattern PUNCTUATION_ABBREVIATION = Pattern.compile(
        "(?iu)(?:^|[\\s(«„\"'])"
            + "(?:т\\.\\s*д|т\\.\\s*п|и\\.\\s*т|им|ул|д|г|стр|рис|см|"
            + "руб|коп|пр|п|кв)\\.$"
    );
    private static final Pattern BAD_DASH = Pattern.compile(
        "(?u)(?:\\s-\\s|\\p{L}—\\p{L}|\\p{L}–\\p{L})"
    );
    private static final Pattern BAD_ORDINAL = Pattern.compile(
        "(?iu)\\b[0-9]+(?:ый|ая|ое|ые|й|я|е)\\b|\\b[0-9]+\\s+(?:ый|ая|ое|ые)\\b"
    );
    private static final Pattern MONEY = Pattern.compile(
        "(?u)([0-9][0-9 \\u00A0]*)(?:\\s*)(₽|руб(?:\\.|ля|лей)?)"
    );
    private static final Pattern EXCLAMATION_CONTEXT = Pattern.compile(
        "(?iu)\\b(?:долгожданн\\p{L}*|новинк\\p{L}*|нов(?:ый|ая|ое|ые|ого|ую)|"
            + "погод\\p{L}*|жар\\p{L}*|мороз\\p{L}*|дожд\\p{L}*|"
            + "снег\\p{L}*|солнц\\p{L}*|холод\\p{L}*|тепл\\p{L}*|"
            + "ветер\\p{L}*)\\b"
    );
    private static final ObjectMapper JSON = new ObjectMapper();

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
            .map(item -> result(item, configuration))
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
        Decision decision = switch (configuration.algorithm()) {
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
                PushConfigurableEvaluatorDeterministicEngine::approvedReference,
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

    private static Decision absence(
        SemanticContentItem content,
        Pattern pattern,
        String violationReason,
        String compliantReason
    ) {
        Match match = firstMatch(content, pattern);
        return match == null
            ? compliant(content, compliantReason)
            : violation(violationReason, match);
    }

    private static Decision emojiCount(
        SemanticContentItem content,
        int maximum
    ) {
        List<Match> emoji = emoji(content);
        if (emoji.size() <= maximum) {
            return compliant(
                content,
                "Количество эмодзи не превышает допустимый максимум "
                    + maximum + "."
            );
        }
        Match excess = emoji.get(maximum);
        return violation(
            "Количество эмодзи превышает допустимый максимум "
                + maximum + ".",
            excess
        );
    }

    private static Decision emojiSpacing(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            for (Span span : emojiSpans(field.value())) {
                if (span.start() == 0) {
                    continue;
                }
                int previous = field.value().codePointBefore(span.start());
                if (Character.isWhitespace(previous)) {
                    continue;
                }
                int start = span.start() - Character.charCount(previous);
                return violation(
                    "Перед эмодзи отсутствует пробел.",
                    new Match(
                        field.field(),
                        field.value().substring(start, span.end())
                    )
                );
            }
        }
        return compliant(content, "Все эмодзи отделены пробелом либо стоят в начале поля.");
    }

    private static Decision emojiPlacement(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            List<Span> spans = emojiSpans(field.value());
            for (int index = 0; index < spans.size(); index++) {
                Span span = spans.get(index);
                if (hasVisibleNonEmojiAfter(
                    field.value(),
                    span.end(),
                    spans,
                    index + 1
                )) {
                    return violation(
                        "Эмодзи расположен не в конце поля.",
                        new Match(
                            field.field(),
                            emojiContextQuote(field.value(), span)
                        )
                    );
                }
            }
            if (spans.isEmpty()) {
                continue;
            }
            Span firstTrailingEmoji = spans.getFirst();
            int previousOffset = firstTrailingEmoji.start();
            while (previousOffset > 0) {
                int previous = field.value().codePointBefore(previousOffset);
                if (!Character.isWhitespace(previous)) {
                    if (prohibitedBeforeEmoji(previous)) {
                        int punctuationStart = previousOffset
                            - Character.charCount(previous);
                        return violation(
                            "Перед эмодзи в конце поля стоит знак препинания.",
                            new Match(
                                field.field(),
                                field.value().substring(
                                    punctuationStart,
                                    firstTrailingEmoji.end()
                                )
                            )
                        );
                    }
                    break;
                }
                previousOffset -= Character.charCount(previous);
            }
        }
        return compliant(
            content,
            "Эмодзи отсутствуют либо расположены в конце поля без знака препинания перед ними."
        );
    }

    private static boolean hasVisibleNonEmojiAfter(
        String value,
        int offset,
        List<Span> spans,
        int spanIndex
    ) {
        int cursor = offset;
        int nextSpanIndex = spanIndex;
        while (cursor < value.length()) {
            if (nextSpanIndex < spans.size()
                && cursor == spans.get(nextSpanIndex).start()) {
                cursor = spans.get(nextSpanIndex).end();
                nextSpanIndex++;
                continue;
            }
            int codePoint = value.codePointAt(cursor);
            if (!Character.isWhitespace(codePoint)) {
                return true;
            }
            cursor += Character.charCount(codePoint);
        }
        return false;
    }

    private static boolean prohibitedBeforeEmoji(int codePoint) {
        return switch (codePoint) {
            case '?', '!', '.', ',', ':', ';' -> true;
            default -> false;
        };
    }

    private static String emojiContextQuote(String value, Span span) {
        int start = span.start();
        if (start > 0) {
            start -= Character.charCount(value.codePointBefore(start));
        }
        int end = span.end();
        if (end < value.length()) {
            end += Character.charCount(value.codePointAt(end));
        }
        return value.substring(start, end);
    }

    private static Decision flagEmoji(SemanticContentItem content) {
        for (FieldValue field : fields(content)) {
            for (Span span : emojiSpans(field.value())) {
                String value = field.value().substring(span.start(), span.end());
                if (isFlagSequence(value)) {
                    return violation(
                        "В тексте найден эмодзи-флаг.",
                        new Match(field.field(), value)
                    );
                }
            }
        }
        return compliant(content, "Эмодзи-флаги в тексте отсутствуют.");
    }

    private static Decision relativeLength(SemanticContentItem content) {
        int title = content.title().codePointCount(0, content.title().length());
        int description = content.description().codePointCount(
            0,
            content.description().length()
        );
        if (description >= title) {
            return compliant(
                content,
                "Описание не короче заголовка: " + description
                    + " против " + title + " символов."
            );
        }
        return new Decision(
            BigDecimal.ZERO,
            "Описание короче заголовка: " + description
                + " против " + title + " символов.",
            anchors(content)
        );
    }

    private static Decision titleLength(
        SemanticContentItem content,
        int plainLimit,
        int emojiLimit
    ) {
        int length = content.title().codePointCount(0, content.title().length());
        boolean containsEmoji = !emojiSpans(content.title()).isEmpty();
        int limit = containsEmoji ? emojiLimit : plainLimit;
        if (length <= limit) {
            return compliant(
                content,
                "Длина заголовка " + length
                    + " не превышает лимит " + limit + "."
            );
        }
        return new Decision(
            BigDecimal.ZERO,
            "Длина заголовка " + length
                + " превышает лимит " + limit + ".",
            List.of(evidence(
                SemanticContentField.TITLE,
                boundedQuote(content.title())
            ))
        );
    }

    private static Decision descriptionLength(
        SemanticContentItem content,
        int fullScoreMax,
        int zeroScoreMin
    ) {
        if (zeroScoreMin <= fullScoreMax) {
            throw new IllegalArgumentException(
                "Description zero-score limit must exceed full-score limit"
            );
        }
        int length = content.description().codePointCount(
            0,
            content.description().length()
        );
        BigDecimal score;
        if (length <= fullScoreMax) {
            score = BigDecimal.ONE;
        } else if (length >= zeroScoreMin) {
            score = BigDecimal.ZERO;
        } else {
            score = BigDecimal.valueOf(zeroScoreMin - length)
                .divide(
                    BigDecimal.valueOf(zeroScoreMin - fullScoreMax),
                    4,
                    RoundingMode.HALF_UP
                )
                .stripTrailingZeros();
        }
        return new Decision(
            score,
            descriptionLengthReason(
                length,
                fullScoreMax,
                zeroScoreMin,
                score
            ),
            List.of(evidence(
                SemanticContentField.DESCRIPTION,
                boundedQuote(content.description())
            ))
        );
    }

    private static String descriptionLengthReason(
        int length,
        int fullScoreMax,
        int zeroScoreMin,
        BigDecimal score
    ) {
        if (length <= fullScoreMax) {
            return "Описание содержит " + symbols(length)
                + " и укладывается в рекомендуемый предел — до "
                + symbols(fullScoreMax) + ".";
        }

        int excess = length - fullScoreMax;
        String prefix = "Описание содержит " + symbols(length) + " — на "
            + symbols(excess) + " больше рекомендуемого предела "
            + symbols(fullScoreMax) + ". ";
        if (length >= zeroScoreMin) {
            return prefix + "При длине " + symbols(zeroScoreMin)
                + " и более оценка равна 0.";
        }

        String percentage = score.movePointRight(2)
            .stripTrailingZeros()
            .toPlainString()
            .replace('.', ',');
        return prefix + "Оценка плавно снижается до 0 при длине "
            + symbols(zeroScoreMin) + "; результат — "
            + percentage + " из 100.";
    }

    private static String symbols(int count) {
        int remainder100 = Math.abs(count) % 100;
        int remainder10 = remainder100 % 10;
        String noun = remainder100 >= 11 && remainder100 <= 14
            ? "символов"
            : remainder10 == 1
                ? "символ"
                : remainder10 >= 2 && remainder10 <= 4
                    ? "символа"
                    : "символов";
        return count + " " + noun;
    }

    private static Decision canonicalReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            ReferencePair pair = referencePair(entry);
            if (pair.target() == null) {
                continue;
            }
            Pattern term = literal(pair.source());
            for (Match match : matches(item.content(), term)) {
                units.add(new Unit(
                    match.quote().equals(pair.target()),
                    match,
                    "ожидается «" + pair.target() + "»"
                ));
            }
            if (!pair.source().equalsIgnoreCase(pair.target())) {
                for (Match match : matches(
                    item.content(),
                    literal(pair.target())
                )) {
                    units.add(new Unit(true, match, "каноническая форма"));
                }
            }
        }
        return fraction(item.content(), units, "Каноническая форма");
    }

    private static Decision unquotedReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            String candidate = entry.value() == null ? entry.term() : entry.value();
            for (FieldValue field : fields(item.content())) {
                Matcher matcher = literal(candidate).matcher(field.value());
                while (matcher.find()) {
                    boolean quoted = matcher.start() > 0
                        && "«\"„“'".indexOf(field.value().charAt(matcher.start() - 1)) >= 0
                        || matcher.end() < field.value().length()
                        && "»\"“'".indexOf(field.value().charAt(matcher.end())) >= 0;
                    units.add(new Unit(!quoted, new Match(
                        field.field(), matcher.group()
                    ), quoted ? "упоминание заключено в кавычки" : "без кавычек"));
                }
            }
        }
        return fraction(item.content(), units, "Упоминания бренда без кавычек");
    }

    private static Decision discountCta(SemanticContentItem content) {
        if (firstMatch(content, DISCOUNT) == null) {
            return compliant(content, "Маркер скидки отсутствует; критерий призыва к действию неприменим.");
        }
        return absenceFraction(content, CTA, "Призыв к действию рядом со скидкой");
    }

    private static Decision numberStyle(
        SemanticContentItem content,
        Pattern prohibited,
        Pattern compliant
    ) {
        List<Unit> units = new ArrayList<>();
        matches(content, prohibited).forEach(match -> units.add(
            new Unit(false, match, "неверный формат числа")
        ));
        matches(content, compliant).forEach(match -> units.add(
            new Unit(true, match, "верный формат числа")
        ));
        return fraction(content, units, "Формат чисел");
    }

    private static Decision discountPlacement(SemanticContentItem content) {
        List<Unit> units = new ArrayList<>();
        matches(content, DISCOUNT).forEach(match -> units.add(new Unit(
            match.field() == SemanticContentField.TITLE,
            match,
            match.field() == SemanticContentField.TITLE
                ? "маркер в заголовке" : "маркер только в описании"
        )));
        return fraction(content, units, "Размещение скидки");
    }

    private static Decision replacementReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            ReferencePair pair = referencePair(entry);
            for (Match match : matches(item.content(), literal(pair.source()))) {
                boolean compliant = pair.target() != null
                    && match.quote().equals(pair.target());
                units.add(new Unit(compliant, match,
                    compliant ? "разрешённая форма" : "требуется замена"
                        + (pair.target() == null ? "" : " на «" + pair.target() + "»")));
            }
            if (pair.target() != null
                && !pair.source().equalsIgnoreCase(pair.target())) {
                for (Match match : matches(
                    item.content(),
                    literal(pair.target())
                )) {
                    units.add(new Unit(true, match, "разрешённая форма"));
                }
            }
        }
        return fraction(item.content(), units, "Словарные формы");
    }

    private static ReferencePair referencePair(DictionaryEntry entry) {
        String target = entry.value();
        String source = entry.term();
        if ((target == null || target.isBlank()) && source.contains("→")) {
            String[] parts = source.split("\\s*→\\s*", 2);
            if (parts.length == 2 && !parts[0].isBlank()
                && !parts[1].isBlank()) {
                source = parts[0].strip();
                target = parts[1].strip();
            }
        }
        return new ReferencePair(
            source,
            target == null || target.isBlank() ? null : target
        );
    }

    private static Decision emojiReference(
        ConfigurableEvaluatorItem item,
        Predicate<DictionaryEntry> policy,
        String metric
    ) {
        Map<String, DictionaryEntry> references = referenceEntries(item).stream()
            .collect(java.util.stream.Collectors.toMap(
                DictionaryEntry::term,
                value -> value,
                (left, right) -> left
            ));
        List<Unit> units = new ArrayList<>();
        for (Match match : emoji(item.content())) {
            DictionaryEntry reference = references.get(match.quote());
            boolean compliant = reference == null || policy.test(reference);
            units.add(new Unit(compliant, match, compliant
                ? reference == null
                    ? "опубликованного запрета нет"
                    : "есть точное разрешение"
                : "есть точное запрещающее решение"));
        }
        return fraction(item.content(), units, metric);
    }

    private static boolean approvedReference(DictionaryEntry entry) {
        String text = referenceText(entry).toLowerCase(Locale.ROOT);
        if (text.contains("false") || text.contains("incompatible")
            || text.contains("unverified") || text.contains("несовмест")
            || text.contains("запрещ")) {
            return false;
        }
        return text.contains("true") || text.contains("approved")
            || text.contains("compatible=true") || text.contains("разреш")
            || text.contains("допуст");
    }

    private static boolean prohibitedReference(DictionaryEntry entry) {
        String text = referenceText(entry).toLowerCase(Locale.ROOT);
        return text.contains("false") || text.contains("prohibited")
            || text.contains("запрещ") || text.contains("несовмест");
    }

    private static String referenceText(DictionaryEntry entry) {
        return entry.term() + " " + Objects.toString(entry.value(), "")
            + " " + Objects.toString(entry.note(), "");
    }

    private static Decision exclamation(SemanticContentItem content) {
        List<Match> marks = matches(content, Pattern.compile("!"));
        if (marks.isEmpty()) {
            return compliant(content, "Восклицательные знаки отсутствуют.");
        }
        return fraction(content, marks.stream().map(match -> new Unit(
            hasExclamationContext(content, match),
            match,
            hasExclamationContext(content, match)
                ? "наблюдаемый контекст новинки или погоды"
                : "наблюдаемый контекст не объясняет знак"
        )).toList(), "Восклицательные знаки");
    }

    private static boolean hasExclamationContext(
        SemanticContentItem content,
        Match match
    ) {
        String source = match.field() == SemanticContentField.TITLE
            ? content.title()
            : content.description();
        return EXCLAMATION_CONTEXT.matcher(source).find();
    }

    private static Decision ownBrandNaming(SemanticContentItem content) {
        Pattern mentions = Pattern.compile("(?iu)\\b(?:Самокат\\p{L}*|наш(?:его|ему|им|их)?\\s+бренд\\p{L}*)\\b");
        List<Unit> units = matches(content, mentions).stream().map(match -> {
            String lower = match.quote().toLowerCase(Locale.ROOT);
            boolean compliant = lower.contains("наш") || match.quote().startsWith("Самокат");
            return new Unit(compliant, match, compliant
                ? "разрешённая форма" : "неверная форма собственного бренда");
        }).toList();
        return fraction(content, units, "Название собственного бренда");
    }

    private static Decision titlePrefix(SemanticContentItem content) {
        String[] words = content.title().strip().split("\\s+");
        Set<String> stop = Set.of("боль", "проблема", "страх", "ошибка", "неудача", "забота");
        List<Unit> units = new ArrayList<>();
        for (int index = 0; index < Math.min(2, words.length); index++) {
            String normalized = words[index].replaceAll("(?u)[^\\p{L}]", "")
                .toLowerCase(Locale.ROOT);
            if (!normalized.isBlank()) {
                units.add(new Unit(!stop.contains(normalized), new Match(
                    SemanticContentField.TITLE, words[index]
                ), stop.contains(normalized) ? "нежелательное слово в начале" : "допустимое слово"));
            }
        }
        return fraction(content, units, "Первые слова заголовка");
    }

    private static Decision prohibitedReferences(ConfigurableEvaluatorItem item) {
        List<Unit> units = new ArrayList<>();
        for (DictionaryEntry entry : referenceEntries(item)) {
            matches(item.content(), literal(entry.term())).forEach(match ->
                units.add(new Unit(false, match, "точное запрещённое словарное совпадение"))
            );
        }
        return fraction(item.content(), units, "Запрещённые словарные выражения");
    }

    private static Decision wordRepetition(SemanticContentItem content) {
        List<String> title = contentWords(content.title());
        List<String> description = contentWords(content.description());
        Set<String> repeated = new HashSet<>(title);
        repeated.retainAll(description);
        int relevant = Math.max(1, new HashSet<>(title).size());
        int compliant = Math.max(0, relevant - repeated.size());
        Match anchor = !repeated.isEmpty()
            ? firstLiteral(content, repeated.iterator().next())
            : new Match(SemanticContentField.TITLE, boundedQuote(content.title()));
        return scoreFraction(
            content, compliant, relevant,
            "Повторы значимых слов между частями", anchor
        );
    }

    private static Decision positioning(SemanticContentItem content) {
        boolean contextAvailable = hasCampaignContext(content);
        JsonNode context = contextAvailable ? campaignContext(content) : null;
        int storefrontCount = contextAvailable
            ? requiredInt(context, "/positioning/storefrontCount")
            : 0;
        int minimumMinutes = contextAvailable
            ? requiredInt(context, "/delivery/minimumMinutes")
            : 0;
        boolean onlineStore = storefrontCount >= 2;
        String fullText = text(content);
        List<Unit> units = new ArrayList<>();
        for (Match mention : matches(content, POSITIONING_CANDIDATE)) {
            boolean compliant;
            String reason;
            if (contextAvailable) {
                compliant = onlineStore
                    ? POSITIONING.matcher(mention.quote()).find()
                    : DELIVERY_SERVICE_POSITIONING.matcher(mention.quote()).find();
                reason = onlineStore
                    ? "для двух и более витрин требуется позиционирование онлайн-магазина"
                    : "для города с одной витриной требуется позиционирование сервиса доставки";
            } else {
                compliant = POSITIONING.matcher(mention.quote()).find()
                    || DELIVERY_SERVICE_POSITIONING.matcher(mention.quote()).find();
                reason = compliant
                    ? "использована одна из опубликованных форм позиционирования"
                    : "формулировка не совпадает с опубликованными формами позиционирования";
            }
            units.add(new Unit(compliant, mention, reason));
        }
        Matcher delivery = DELIVERY_CLAIM.matcher(fullText);
        while (delivery.find()) {
            boolean usesMinimumWording = delivery.group()
                .toLowerCase(Locale.ROOT)
                .contains("от");
            boolean compliant = usesMinimumWording
                && (!contextAvailable
                    || Integer.parseInt(delivery.group(1)) == minimumMinutes);
            units.add(new Unit(compliant, locate(content, delivery.group()),
                compliant
                    ? "минимальный срок сформулирован через «от»"
                    : contextAvailable
                        ? "срок или предлог не совпадает с точным контекстом доставки"
                        : "фиксированный срок ошибочно сформулирован через «за»"));
        }
        return fraction(content, units, "Позиционирование и доставка");
    }

    private static boolean hasCampaignContext(SemanticContentItem content) {
        return !Objects.toString(content.campaignContext(), "").isBlank();
    }

    private static JsonNode campaignContext(SemanticContentItem content) {
        try {
            JsonNode value = JSON.readTree(Objects.toString(
                content.campaignContext(),
                ""
            ));
            if (value == null || !value.isObject()) {
                throw new IllegalArgumentException(
                    "Campaign context must be an object"
                );
            }
            return value;
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalArgumentException(
                "Campaign context must be valid JSON",
                error
            );
        }
    }

    private static int requiredInt(JsonNode context, String pointer) {
        JsonNode value = context.at(pointer);
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException(
                "Required campaign context value is missing: " + pointer
            );
        }
        return value.intValue();
    }

    private static Decision darkstore(SemanticContentItem content) {
        boolean darkstore;
        if (hasCampaignContext(content)) {
            String context = Objects.toString(content.campaignContext(), "");
            darkstore = context.contains("\"type\":\"DARKSTORE\"");
        } else {
            darkstore = DARKSTORE_MENTION.matcher(text(content)).find();
        }
        if (!darkstore) {
            return compliant(
                content,
                "В тексте не указан объект типа «даркстор»."
            );
        }
        return absenceFraction(content, Pattern.compile("(?iuU)\\bсклад\\p{L}*\\b"),
            "Термин «склад» для даркстора");
    }

    private static Decision typographicQuotes(SemanticContentItem content) {
        List<Unit> units = new ArrayList<>();
        matches(content, TYPOGRAPHIC_QUOTE).forEach(match -> units.add(
            new Unit(true, match, "типографская кавычка")
        ));
        matches(content, STRAIGHT_QUOTE).forEach(match -> units.add(
            new Unit(false, match, "прямая кавычка")
        ));
        return fraction(content, units, "Кавычки");
    }

    private static Decision money(SemanticContentItem content) {
        List<Unit> units = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            Matcher matcher = MONEY.matcher(field.value());
            while (matcher.find()) {
                String amount = matcher.group(1);
                String digits = amount.replaceAll("\\s", "");
                boolean grouped = digits.length() <= 3
                    || amount.matches("[0-9]{1,3}(?:[ \\u00A0][0-9]{3})+");
                units.add(new Unit(grouped, new Match(field.field(), matcher.group()),
                    grouped ? "разряды разделены" : "нет разделения разрядов"));
            }
        }
        return fraction(content, units, "Формат денежных сумм");
    }

    private static Decision punctuationSpacing(
        SemanticContentItem content
    ) {
        List<Unit> units = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            String value = field.value();
            for (int offset = 0; offset < value.length();) {
                int punctuation = value.codePointAt(offset);
                int punctuationEnd = offset + Character.charCount(punctuation);
                if (offset == 0
                    || !isSpacingPunctuation(punctuation)
                    || punctuationEnd >= value.length()) {
                    offset = punctuationEnd;
                    continue;
                }
                int previousOffset = value.offsetByCodePoints(offset, -1);
                int previous = value.codePointAt(previousOffset);
                int immediateNext = value.codePointAt(punctuationEnd);
                if (!isTextBoundaryEnd(previous)
                    || excludedSpacingBoundary(
                        value,
                        offset,
                        punctuation,
                        previous,
                        immediateNext
                    )) {
                    offset = punctuationEnd;
                    continue;
                }

                int nextOffset = punctuationEnd;
                while (nextOffset < value.length()
                    && Character.isWhitespace(value.codePointAt(nextOffset))) {
                    nextOffset += Character.charCount(value.codePointAt(nextOffset));
                }
                if (nextOffset >= value.length()) {
                    offset = punctuationEnd;
                    continue;
                }
                int next = value.codePointAt(nextOffset);
                if (!isTextBoundaryStart(next)
                    || punctuation == '.' && !sentenceStart(value, nextOffset)) {
                    offset = punctuationEnd;
                    continue;
                }

                boolean compliant = nextOffset > punctuationEnd;
                int quoteEnd = nextOffset + Character.charCount(next);
                units.add(new Unit(
                    compliant,
                    new Match(
                        field.field(),
                        value.substring(offset, quoteEnd)
                    ),
                    compliant
                        ? "после знака есть пробел"
                        : "после знака отсутствует пробел"
                ));
                offset = punctuationEnd;
            }
        }
        return fraction(content, units, "Пробелы после знаков препинания");
    }

    private static boolean excludedSpacingBoundary(
        String value,
        int offset,
        int punctuation,
        int previous,
        int next
    ) {
        if (punctuation == '.' && (previous == '.' || next == '.')) {
            return true;
        }
        if ((punctuation == ',' || punctuation == '.')
            && Character.isDigit(previous) && Character.isDigit(next)) {
            return true;
        }
        if (punctuation == ':'
            && Character.isDigit(previous) && Character.isDigit(next)) {
            return true;
        }
        return punctuation == '.' && PUNCTUATION_ABBREVIATION.matcher(
            value.substring(0, offset + 1)
        ).find();
    }

    private static boolean sentenceStart(String value, int offset) {
        int next = value.codePointAt(offset);
        if (Character.isUpperCase(next) || Character.isDigit(next)) {
            return true;
        }
        if (!isOpeningQuoteOrBracket(next)) {
            return false;
        }
        int after = offset + Character.charCount(next);
        return after < value.length()
            && Character.isUpperCase(value.codePointAt(after));
    }

    private static boolean isSpacingPunctuation(int value) {
        return value == ',' || value == ';' || value == ':' || value == '.'
            || value == '!' || value == '?';
    }

    private static boolean isTextBoundaryEnd(int value) {
        return Character.isLetterOrDigit(value)
            || value == '»' || value == '”' || value == '\"' || value == '\''
            || value == ')' || value == ']' || value == '}';
    }

    private static boolean isTextBoundaryStart(int value) {
        return Character.isLetterOrDigit(value) || isOpeningQuoteOrBracket(value);
    }

    private static boolean isOpeningQuoteOrBracket(int value) {
        return value == '«' || value == '„' || value == '“' || value == '\"'
            || value == '\'' || value == '(' || value == '[' || value == '{';
    }

    private static Decision absenceFraction(
        SemanticContentItem content,
        Pattern pattern,
        String metric
    ) {
        List<Match> matches = matches(content, pattern);
        return matches.isEmpty()
            ? compliant(content, metric + ": нарушений не найдено.")
            : fraction(content, matches.stream().map(match ->
                new Unit(false, match, "наблюдаемое нарушение")
            ).toList(), metric);
    }

    private static Decision fraction(
        SemanticContentItem content,
        List<Unit> units,
        String metric
    ) {
        if (units.isEmpty()) {
            return compliant(content, metric + ": релевантные единицы не найдены.");
        }
        long compliant = units.stream().filter(Unit::compliant).count();
        Unit evidence = units.stream().filter(unit -> !unit.compliant())
            .findFirst().orElse(units.getFirst());
        return scoreFraction(content, (int) compliant, units.size(), metric, evidence.match());
    }

    private static Decision scoreFraction(
        SemanticContentItem content,
        int compliant,
        int total,
        String metric,
        Match anchor
    ) {
        BigDecimal score = BigDecimal.valueOf(compliant)
            .divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP)
            .stripTrailingZeros();
        return new Decision(score, metric + ": соответствует " + compliant
            + " из " + total + "; оценка " + score.toPlainString() + ".",
            List.of(evidence(anchor.field(), anchor.quote())));
    }

    private static Pattern literal(String value) {
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(value)
            + "(?![\\p{L}\\p{N}])");
    }

    private static List<DictionaryEntry> referenceEntries(ConfigurableEvaluatorItem item) {
        return item.referenceMaterials().stream()
            .flatMap(material -> material.entries().stream())
            .toList();
    }

    private static List<Match> matches(SemanticContentItem content, Pattern pattern) {
        List<Match> result = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            Matcher matcher = pattern.matcher(field.value());
            while (matcher.find()) {
                result.add(new Match(field.field(), matcher.group()));
            }
        }
        return List.copyOf(result);
    }

    private static String text(SemanticContentItem content) {
        return content.title() + "\n" + content.description();
    }

    private static Match locate(SemanticContentItem content, String quote) {
        if (content.title().contains(quote)) {
            return new Match(SemanticContentField.TITLE, quote);
        }
        return new Match(SemanticContentField.DESCRIPTION, quote);
    }

    private static Match firstLiteral(SemanticContentItem content, String word) {
        Match match = firstMatch(content, literal(word));
        return match == null
            ? new Match(SemanticContentField.TITLE, boundedQuote(content.title()))
            : match;
    }

    private static List<String> contentWords(String value) {
        return Pattern.compile("(?iu)[\\p{L}]{3,}").matcher(value).results()
            .map(result -> result.group().toLowerCase(Locale.ROOT))
            .filter(word -> !Set.of("для", "или", "уже", "это", "как", "что", "ваш", "наш").contains(word))
            .distinct()
            .toList();
    }

    private static Decision compliant(
        SemanticContentItem content,
        String reason
    ) {
        return new Decision(BigDecimal.ONE, reason, anchors(content));
    }

    private static Decision violation(String reason, Match match) {
        return new Decision(
            BigDecimal.ZERO,
            reason,
            List.of(evidence(match.field(), match.quote()))
        );
    }

    private static List<EvaluatorScoreEvidence> anchors(
        SemanticContentItem content
    ) {
        List<EvaluatorScoreEvidence> evidence = new ArrayList<>(2);
        if (!content.title().isBlank()) {
            evidence.add(evidence(
                SemanticContentField.TITLE,
                boundedQuote(content.title())
            ));
        }
        if (!content.description().isBlank()) {
            evidence.add(evidence(
                SemanticContentField.DESCRIPTION,
                boundedQuote(content.description())
            ));
        }
        if (evidence.isEmpty()) {
            throw new IllegalArgumentException(
                "Deterministic evaluator content cannot be empty"
            );
        }
        return List.copyOf(evidence);
    }

    private static EvaluatorScoreEvidence evidence(
        SemanticContentField field,
        String quote
    ) {
        return new EvaluatorScoreEvidence(field, quote, 1);
    }

    private static String boundedQuote(String value) {
        if (value.length() <= 1_024) {
            return value;
        }
        int end = 1_024;
        if (Character.isHighSurrogate(value.charAt(end - 1))
            && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end);
    }

    private static Match firstMatch(
        SemanticContentItem content,
        Pattern pattern
    ) {
        for (FieldValue field : fields(content)) {
            Matcher matcher = pattern.matcher(field.value());
            if (matcher.find()) {
                return new Match(field.field(), matcher.group());
            }
        }
        return null;
    }

    private static List<Match> emoji(SemanticContentItem content) {
        List<Match> result = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            emojiSpans(field.value()).forEach(span -> result.add(new Match(
                field.field(),
                field.value().substring(span.start(), span.end())
            )));
        }
        return List.copyOf(result);
    }

    private static List<FieldValue> fields(SemanticContentItem content) {
        return List.of(
            new FieldValue(SemanticContentField.TITLE, content.title()),
            new FieldValue(
                SemanticContentField.DESCRIPTION,
                content.description()
            )
        );
    }

    static List<Span> emojiSpans(String value) {
        List<Span> result = new ArrayList<>();
        int offset = 0;
        while (offset < value.length()) {
            int codePoint = value.codePointAt(offset);
            if (!isEmojiBase(codePoint)
                && !isKeycapStart(value, offset)) {
                offset += Character.charCount(codePoint);
                continue;
            }
            int start = offset;
            offset += Character.charCount(codePoint);
            if (regionalIndicator(codePoint)
                && offset < value.length()
                && regionalIndicator(value.codePointAt(offset))) {
                offset += Character.charCount(value.codePointAt(offset));
            }
            offset = consumeEmojiSuffix(value, offset);
            while (offset < value.length()
                && value.codePointAt(offset) == 0x200D) {
                int joiner = offset;
                offset += Character.charCount(0x200D);
                if (offset >= value.length()
                    || !isEmojiBase(value.codePointAt(offset))) {
                    offset = joiner;
                    break;
                }
                int next = value.codePointAt(offset);
                offset += Character.charCount(next);
                offset = consumeEmojiSuffix(value, offset);
            }
            result.add(new Span(start, offset));
        }
        return List.copyOf(result);
    }

    private static int consumeEmojiSuffix(String value, int offset) {
        int result = offset;
        while (result < value.length()) {
            int next = value.codePointAt(result);
            if (next == 0xFE0F
                || next == 0x20E3
                || next >= 0x1F3FB && next <= 0x1F3FF
                || next >= 0xE0020 && next <= 0xE007F) {
                result += Character.charCount(next);
                continue;
            }
            break;
        }
        return result;
    }

    private static boolean isEmojiBase(int value) {
        return regionalIndicator(value)
            || value >= 0x1F000 && value <= 0x1FAFF
            || value >= 0x2600 && value <= 0x27BF
            || value >= 0x2300 && value <= 0x23FF
            || value >= 0x2B00 && value <= 0x2BFF;
    }

    private static boolean isKeycapStart(String value, int offset) {
        int first = value.codePointAt(offset);
        if (!(first >= '0' && first <= '9'
            || first == '#' || first == '*')) {
            return false;
        }
        int nextOffset = offset + Character.charCount(first);
        if (nextOffset < value.length()
            && value.codePointAt(nextOffset) == 0xFE0F) {
            nextOffset += Character.charCount(0xFE0F);
        }
        return nextOffset < value.length()
            && value.codePointAt(nextOffset) == 0x20E3;
    }

    private static boolean regionalIndicator(int value) {
        return value >= 0x1F1E6 && value <= 0x1F1FF;
    }

    private static boolean isFlagSequence(String value) {
        int[] codePoints = value.codePoints().toArray();
        return codePoints.length >= 2
            && regionalIndicator(codePoints[0])
            && regionalIndicator(codePoints[1])
            || codePoints.length > 2
            && codePoints[0] == 0x1F3F4
            && codePoints[codePoints.length - 1] == 0xE007F;
    }

    private record Decision(
        BigDecimal score,
        String reason,
        List<EvaluatorScoreEvidence> evidence
    ) {
        private Decision {
            score = Objects.requireNonNull(score, "score");
            reason = Objects.requireNonNull(reason, "reason");
            evidence = List.copyOf(evidence);
        }
    }

    private record Match(SemanticContentField field, String quote) {
    }

    private record Unit(boolean compliant, Match match, String note) {
    }

    private record ReferencePair(String source, String target) {
    }

    private record FieldValue(
        SemanticContentField field,
        String value
    ) {
    }

    record Span(int start, int end) {
    }
}
