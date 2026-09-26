package com.svedentsov.qa.pushquality.application.deterministic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.SemanticContentField;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticContentItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.FieldValue;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Match;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Span;
import com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicDecision.Unit;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.anchors;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.boundedQuote;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.compliant;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.contentWords;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.emojiSpans;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.evidence;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.fields;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.firstLiteral;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.firstMatch;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.fraction;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.locate;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.matches;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.scoreFraction;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.text;
import static com.svedentsov.qa.pushquality.application.deterministic.PushDeterministicTextEvidence.violation;

/** Pure rule or evidence operations used by the deterministic evaluator. */
public final class PushConfigurableTextRuleEvaluator {
    private PushConfigurableTextRuleEvaluator() {}

    public static final Pattern AGE_MARKER = Pattern.compile(
        "(?iu)(?:\\b18\\s*\\+|\\bдля\\s+взрослых\\b)"
    );

    public static final Pattern RAW_EXTERNAL_LINK = Pattern.compile(
        "(?iu)(?:https?://|www\\.)[^\\s<>]+"
    );

    public static final Pattern QUESTION_MARK = Pattern.compile("[?？]");

    static final Pattern DISCOUNT = Pattern.compile(
        "(?iuU)\\bскид(?:ка|ки|ку|кой|ок|ке)\\b"
    );

    public static final Pattern DIGIT_PERCENT = Pattern.compile(
        "(?u)\\b[0-9]{1,3}\\s*%"
    );

    static final Pattern CTA = Pattern.compile(
        "(?iu)\\b(?:закаж(?:ите|и)|куп(?:ите|и)|забер(?:ите|и)|" +
            "выбер(?:ите|и)|откройте|переходите|успейте|берите)\\b"
    );

    public static final Pattern SPELLED_PERCENT = Pattern.compile(
        "(?iu)[\\p{L}-]+\\s+процент(?:а|ов)?"
    );

    public static final Pattern SMALL_DIGIT = Pattern.compile(
        "(?<![\\p{L}\\p{N}.,\\-–—])[0-9]"
            + "(?![\\p{L}\\p{N}%]|[.,][0-9]|:[0-9]|[\\-–—][0-9])"
    );

    public static final Pattern SMALL_WORD = Pattern.compile(
        "(?iu)(?<!\\p{L})(?:ноль|один|одна|одно|два|две|три|четыре|пять|" +
            "шесть|семь|восемь|девять)(?!\\p{L})"
    );

    public static final Pattern LARGE_DIGIT = Pattern.compile(
        "(?<![\\p{L}\\p{N}])(?:[1-9][0-9]+)(?![\\p{L}\\p{N}])"
    );

    public static final Pattern LARGE_WORD = Pattern.compile(
        "(?iu)(?<!\\p{L})(?:десять|одиннадцать|двенадцать|тринадцать|" +
            "четырнадцать|пятнадцать|шестнадцать|семнадцать|" +
            "восемнадцать|девятнадцать|двадцать|тридцать|сорок|" +
            "пятьдесят|шестьдесят|семьдесят|восемьдесят|девяносто|сто)(?!\\p{L})"
    );

    public static final Pattern HOLIDAY = Pattern.compile(
        "(?iu)\\b(?:день\\s+святого\\s+валентина|8\\s+марта|" +
            "23\\s+февраля|новый\\s+год|рождество|пасха)\\b"
    );

    public static final Pattern IMPOLITE_YOU = Pattern.compile(
        "(?iu)\\b(?:ты|тебе|тебя|тобой|твой|твоя|твои|твоё|забери)\\b|\\bВы\\b"
    );

    public static final Pattern SUPERLATIVE = Pattern.compile(
        "(?iu)\\b(?:лучш(?:ий|ая|ее|ие)|сам(?:ый|ая|ое|ые)|" +
            "единственн(?:ый|ая|ое|ые)|идеальн(?:ый|ая|ое|ые)|" +
            "максимальн(?:ый|ая|ое|ые))\\b"
    );

    public static final Pattern COURIER_FORBIDDEN = Pattern.compile(
        "(?iuU)\\b(?:наш(?:и|его|ему|им|их)?\\s+курьер(?:ы|а|у|ом|ов)?|" +
            "курьер(?:ы|а|у|ом|ов)?\\s+Самоката|" +
            "курьер(?:ы)?\\s+(?:службы|сервисов\\s+доставки)\\s+Самоката|" +
            "курьер\\s+(?:в\\s+)?(?:интернет|онлайн)[- ]магазина|" +
            "курьер\\s*\\(Самокат\\))(?=$|[^\\p{L}\\p{N}])"
    );

    static final Pattern POSITIONING = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*онлайн-магазин\\s+продуктов\\s+и\\s+товаров\\s+для\\s+дома\\b"
    );

    static final Pattern DELIVERY_SERVICE_POSITIONING = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*сервис\\s+доставки\\s+продуктов\\b"
    );

    static final Pattern POSITIONING_CANDIDATE = Pattern.compile(
        "(?iuU)\\bСамокат\\s*[—-]\\s*[^\\n.!?]*(?:онлайн[- ]?магазин|сервис|" +
            "доставк\\p{L}*|продукт\\p{L}*|товар\\p{L}*|склад\\p{L}*|" +
            "даркстор\\p{L}*)[^\\n.!?]*"
    );

    static final Pattern DELIVERY_CLAIM = Pattern.compile(
        "(?iuU)\\bдостав(?:им|ит|ка)\\s+(?:от|за)\\s+([0-9]{1,4})\\s+минут"
    );

    static final Pattern DARKSTORE_MENTION = Pattern.compile(
        "(?iuU)\\bдаркстор\\p{L}*\\b"
    );

    static final Pattern TYPOGRAPHIC_QUOTE = Pattern.compile(
        "[«»„“]"
    );

    static final Pattern STRAIGHT_QUOTE = Pattern.compile(
        "\\\"|(?<!\\p{L})'|'(?!\\p{L})"
    );

    static final Pattern PUNCTUATION_URL = Pattern.compile(
        "(?iu)(?:https?://|www\\.)[^\\s<>]+"
    );

    static final Pattern PUNCTUATION_ABBREVIATION = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}])(?:"
            + "и\\s+т\\.\\s*(?:д|п)\\."
            + "|т\\.\\s*(?:д|п|е|к)\\."
            + "|(?:им|ул|д|г|стр|рис|см|руб|коп|пр|п|кв)\\."
            + "|(?:e\\.g|i\\.e|etc)\\."
            + ")"
    );

    public static final Pattern BAD_DASH = Pattern.compile(
        "(?u)(?:\\s-\\s|\\p{L}—\\p{L}|\\p{L}–\\p{L})"
    );

    public static final Pattern BAD_ORDINAL = Pattern.compile(
        "(?iu)\\b[0-9]+(?:ый|ая|ое|ые|й|я|е)\\b|\\b[0-9]+\\s+(?:ый|ая|ое|ые)\\b"
    );

    static final Pattern MONEY = Pattern.compile(
        "(?u)([0-9][0-9 \\u00A0]*)(?:\\s*)(₽|руб(?:\\.|ля|лей)?)"
    );

    static final Pattern EXCLAMATION_CONTEXT = Pattern.compile(
        "(?iu)\\b(?:долгожданн\\p{L}*|новинк\\p{L}*|нов(?:ый|ая|ое|ые|ого|ую)|"
            + "погод\\p{L}*|жар\\p{L}*|мороз\\p{L}*|дожд\\p{L}*|"
            + "снег\\p{L}*|солнц\\p{L}*|холод\\p{L}*|тепл\\p{L}*|"
            + "ветер\\p{L}*)\\b"
    );

    private static final ObjectMapper JSON = new ObjectMapper();

    public static PushDeterministicDecision absence(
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

    public static PushDeterministicDecision relativeLength(SemanticContentItem content) {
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
        return new PushDeterministicDecision(
            BigDecimal.ZERO,
            "Описание короче заголовка: " + description
                + " против " + title + " символов.",
            anchors(content)
        );
    }

    public static PushDeterministicDecision titleLength(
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
        return new PushDeterministicDecision(
            BigDecimal.ZERO,
            "Длина заголовка " + length
                + " превышает лимит " + limit + ".",
            List.of(evidence(
                SemanticContentField.TITLE,
                boundedQuote(content.title())
            ))
        );
    }

    public static PushDeterministicDecision descriptionLength(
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
        return new PushDeterministicDecision(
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

    static String descriptionLengthReason(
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

    static String symbols(int count) {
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

    public static PushDeterministicDecision discountCta(SemanticContentItem content) {
        if (firstMatch(content, DISCOUNT) == null) {
            return compliant(content, "Маркер скидки отсутствует; критерий призыва к действию неприменим.");
        }
        return absenceFraction(content, CTA, "Призыв к действию рядом со скидкой");
    }

    public static PushDeterministicDecision numberStyle(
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

    public static PushDeterministicDecision discountPlacement(SemanticContentItem content) {
        List<Unit> units = new ArrayList<>();
        matches(content, DISCOUNT).forEach(match -> units.add(new Unit(
            match.field() == SemanticContentField.TITLE,
            match,
            match.field() == SemanticContentField.TITLE
                ? "маркер в заголовке" : "маркер только в описании"
        )));
        return fraction(content, units, "Размещение скидки");
    }

    public static PushDeterministicDecision exclamation(SemanticContentItem content) {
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

    static boolean hasExclamationContext(
        SemanticContentItem content,
        Match match
    ) {
        String source = match.field() == SemanticContentField.TITLE
            ? content.title()
            : content.description();
        return EXCLAMATION_CONTEXT.matcher(source).find();
    }

    public static PushDeterministicDecision ownBrandNaming(SemanticContentItem content) {
        Pattern mentions = Pattern.compile("(?iu)\\b(?:Самокат\\p{L}*|наш(?:его|ему|им|их)?\\s+бренд\\p{L}*)\\b");
        List<Unit> units = matches(content, mentions).stream().map(match -> {
            String lower = match.quote().toLowerCase(Locale.ROOT);
            boolean compliant = lower.contains("наш") || match.quote().startsWith("Самокат");
            return new Unit(compliant, match, compliant
                ? "разрешённая форма" : "неверная форма собственного бренда");
        }).toList();
        return fraction(content, units, "Название собственного бренда");
    }

    public static PushDeterministicDecision titlePrefix(SemanticContentItem content) {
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

    public static PushDeterministicDecision wordRepetition(SemanticContentItem content) {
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

    public static PushDeterministicDecision positioning(SemanticContentItem content) {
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

    static boolean hasCampaignContext(SemanticContentItem content) {
        return !Objects.toString(content.campaignContext(), "").isBlank();
    }

    static JsonNode campaignContext(SemanticContentItem content) {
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

    static int requiredInt(JsonNode context, String pointer) {
        JsonNode value = context.at(pointer);
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException(
                "Required campaign context value is missing: " + pointer
            );
        }
        return value.intValue();
    }

    public static PushDeterministicDecision darkstore(SemanticContentItem content) {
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

    public static PushDeterministicDecision typographicQuotes(SemanticContentItem content) {
        List<Unit> units = new ArrayList<>();
        matches(content, TYPOGRAPHIC_QUOTE).forEach(match -> units.add(
            new Unit(true, match, "типографская кавычка")
        ));
        matches(content, STRAIGHT_QUOTE).forEach(match -> units.add(
            new Unit(false, match, "прямая кавычка")
        ));
        return fraction(content, units, "Кавычки");
    }

    public static PushDeterministicDecision money(SemanticContentItem content) {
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

    public static PushDeterministicDecision punctuationSpacing(
        SemanticContentItem content
    ) {
        List<Unit> units = new ArrayList<>();
        for (FieldValue field : fields(content)) {
            String value = field.value();
            Set<Integer> protectedPunctuation = protectedPunctuationOffsets(
                value
            );
            List<Span> emoji = emojiSpans(value);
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
                    || protectedPunctuation.contains(offset)
                    || isEllipsisBoundary(
                        punctuation,
                        previous,
                        immediateNext
                    )
                    || isDecimalOrTimeBoundary(
                        punctuation,
                        previous,
                        immediateNext
                    )) {
                    offset = punctuationEnd;
                    continue;
                }

                int nextOffset = punctuationEnd;
                while (nextOffset < value.length()
                    && isSpace(value.codePointAt(nextOffset))) {
                    nextOffset += Character.charCount(value.codePointAt(nextOffset));
                }
                if (nextOffset >= value.length()) {
                    offset = punctuationEnd;
                    continue;
                }
                int next = value.codePointAt(nextOffset);
                if (isDashLike(next)
                    || isEmojiAt(emoji, nextOffset)
                    || !isTextBoundaryStart(next)) {
                    offset = punctuationEnd;
                    continue;
                }

                boolean compliant = value.charAt(punctuationEnd) == ' ';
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

    static Set<Integer> protectedPunctuationOffsets(String value) {
        Set<Integer> protectedOffsets = new HashSet<>();
        markPunctuationInMatches(value, PUNCTUATION_URL, protectedOffsets);
        markPunctuationInMatches(
            value,
            PUNCTUATION_ABBREVIATION,
            protectedOffsets
        );
        return protectedOffsets;
    }

    static void markPunctuationInMatches(
        String value,
        Pattern pattern,
        Set<Integer> protectedOffsets
    ) {
        Matcher matcher = pattern.matcher(value);
        while (matcher.find()) {
            for (int offset = matcher.start(); offset < matcher.end();) {
                int codePoint = value.codePointAt(offset);
                if (isSpacingPunctuation(codePoint)) {
                    protectedOffsets.add(offset);
                }
                offset += Character.charCount(codePoint);
            }
        }
    }

    static boolean isEllipsisBoundary(
        int punctuation,
        int previous,
        int next
    ) {
        return punctuation == '.'
            && (previous == '.' || previous == '…'
                || next == '.' || next == '…');
    }

    static boolean isDecimalOrTimeBoundary(
        int punctuation,
        int previous,
        int next
    ) {
        return (punctuation == ',' || punctuation == '.'
                || punctuation == ':')
            && Character.isDigit(previous)
            && Character.isDigit(next);
    }

    static boolean isEmojiAt(List<Span> emoji, int offset) {
        return emoji.stream().anyMatch(span ->
            offset >= span.start() && offset < span.end()
        );
    }

    static boolean isSpace(int value) {
        return Character.isWhitespace(value) || Character.isSpaceChar(value);
    }

    static boolean isSpacingPunctuation(int value) {
        return value == ',' || value == ';' || value == ':' || value == '.'
            || value == '!' || value == '?' || value == '，'
            || value == '；' || value == '：' || value == '。'
            || value == '！' || value == '？';
    }

    static boolean isDashLike(int value) {
        return value == '-' || value == '‐' || value == '‑'
            || value == '‒' || value == '–' || value == '—'
            || value == '―' || value == '−';
    }

    static boolean isTextBoundaryEnd(int value) {
        return Character.isLetterOrDigit(value)
            || value == '»' || value == '”' || value == '\"' || value == '\''
            || value == ')' || value == ']' || value == '}';
    }

    static boolean isTextBoundaryStart(int value) {
        return Character.isLetterOrDigit(value) || isOpeningQuoteOrBracket(value);
    }

    static boolean isOpeningQuoteOrBracket(int value) {
        return value == '«' || value == '„' || value == '“' || value == '\"'
            || value == '\'' || value == '(' || value == '[' || value == '{';
    }

    public static PushDeterministicDecision absenceFraction(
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

}
