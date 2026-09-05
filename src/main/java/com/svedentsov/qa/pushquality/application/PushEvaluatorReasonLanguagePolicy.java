package com.svedentsov.qa.pushquality.application;

import java.util.regex.Pattern;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Platform output contract for human-readable numeric evaluator reasons.
 */
final class PushEvaluatorReasonLanguagePolicy {

    static final int MINIMUM_EXPLANATION_CYRILLIC_WORDS = 3;
    private static final String RUSSIAN_WORD = "[А-Яа-яЁё]{2,24}";
    private static final String RUSSIAN_SENTENCE_START =
        "[А-ЯЁ][А-Яа-яЁё]{1,23}";
    private static final String RUSSIAN_SHORT_WORD = "[А-Яа-яЁё]";
    private static final String WORD_SEPARATOR =
        "[ .,;:!?…—–()«»'/0-9A-Za-z+=_%№-]{1,4}";
    private static final String RUSSIAN_WORD_SEPARATOR =
        WORD_SEPARATOR + "(" + RUSSIAN_SHORT_WORD + WORD_SEPARATOR
            + "){0,1}";
    private static final String RUSSIAN_SENTENCE_TAIL_WORD =
        "(" + RUSSIAN_WORD + "|" + RUSSIAN_SHORT_WORD + ")";
    private static final String RUSSIAN_SENTENCE_PREFIX =
        RUSSIAN_SENTENCE_START + RUSSIAN_WORD_SEPARATOR
            + RUSSIAN_WORD + RUSSIAN_WORD_SEPARATOR + RUSSIAN_WORD;
    private static final String RUSSIAN_SENTENCE =
        RUSSIAN_SENTENCE_PREFIX + "(" + RUSSIAN_WORD_SEPARATOR
            + RUSSIAN_SENTENCE_TAIL_WORD + "){0,18}";
    private static final String NUMERIC_VALUE =
        "(0([.,][0-9]{1,4}){0,1}|1([.,]0{1,4}){0,1})";
    /**
     * Portable provider-side guard for the canonical novelty sentence.
     *
     * <p>The provider grammar accepts only the small regular-expression
     * subset used by the configured structured-output backend: anchors,
     * character classes, groups and ordinary quantifiers. The Java policy
     * remains authoritative for language quality and sentence form.</p>
     */
    static final String NOVELTY_JSON_SCHEMA_PATTERN =
        "^" + RUSSIAN_SENTENCE + "[.!?…]$";
    static final String FORMAT_FIT_JSON_SCHEMA_PATTERN =
        "^Оценка формата[ ]{0,3}:[ ]{0,3}связность[ ]{0,3}—[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3},[ ]{0,3}условия[ ]{0,3}—[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3},[ ]{0,3}понятность[ ]{0,3}—[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3},[ ]{0,3}пригодность[ ]{0,3}—[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3},[ ]{0,3}итоговая оценка[ ]{0,3}—[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3}[.;][ ]{0,3}" + RUSSIAN_SENTENCE
            + "[.!?…]$";
    static final String PART_COHERENCE_JSON_SCHEMA_PATTERN =
        "^M[ ]{0,3}=[ ]{0,3}" + NUMERIC_VALUE
            + "[ ]{0,3};[ ]{0,3}N[ ]{0,3}=[ ]{0,3}" + NUMERIC_VALUE
            + "[ ]{0,3};[ ]{0,3}R[ ]{0,3}=[ ]{0,3}" + NUMERIC_VALUE
            + "[ ]{0,3};[ ]{0,3}[(]M[+]N[+]R[)]/3[ ]{0,3}=[ ]{0,3}"
            + NUMERIC_VALUE
            + "[ ]{0,3}[.;][ ]{0,3}" + RUSSIAN_SENTENCE
            + "[.!?…]$";
    static final String JSON_SCHEMA_DESCRIPTION =
        "Одно или два полных содержательных предложения на русском языке "
            + "минимум из "
            + MINIMUM_EXPLANATION_CYRILLIC_WORDS
            + " русских слов; если оно начинается непосредственно с "
            + "русского слова, первая буква должна быть прописной; "
            + "коэффициентный префикс вроде M=… допустим перед русским "
            + "объяснением; "
            + "объяснение должно заканчиваться точкой, восклицательным "
            + "или вопросительным знаком либо многоточием; не код, не "
            + "число и не английский текст.";
    private static final Pattern URL = Pattern.compile(
        "(?iu)\\b(?:https?://|www\\.)\\S+"
    );
    private static final Pattern CYRILLIC_WORD = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_])[А-ЯЁ][А-ЯЁ-]+"
    );
    private static final Pattern LATIN_WORD = Pattern.compile(
        "(?iu)(?<![\\p{L}\\p{N}_])[A-Z][A-Z'-]+"
    );
    private static final Set<String> NON_EXPLANATIONS = Set.of(
        "наблюдаемые признаки соответствуют критерию",
        "оценка объяснена на русском языке по наблюдаемому критерию",
        "заголовок, описание, сегмент, справочник, контекст, оценка, "
            + "среднее, поле, цитата"
    );
    private static final Pattern STOCK_CALIBRATION_REASON = Pattern.compile(
        "(?iu)^(?:(?:фрагмент\\s+)?«[^»]+»(?:\\s+и\\s+«[^»]+»)*:\\s*)?(?:"
            + "наблюдаемое отклонение максимально;\\s*оценка\\s*0"
            + "|содержит максимальное наблюдаемое отклонение;\\s*"
            + "оценка\\s*0"
            + "|наблюдаемого отклонения(?: этой метрики)? нет;\\s*"
            + "оценка\\s*[01]"
            + "|соответствие частичное;\\s*расч[её]тная оценка\\s*"
            + "[0-9]+(?:[,.][0-9]+)?(?:,?\\s*без округления к "
            + "фиксированной ступени)?"
            + "|все релевантные единицы проверки «[^»]+» "
            + "соответствуют критерию;\\s*оценка\\s*1"
            + "|ни одна релевантная единица проверки «[^»]+» "
            + "не соответствует критерию;\\s*оценка\\s*0"
            + "|часть релевантных единиц проверки «[^»]+» "
            + "соответствует критерию;\\s*расч[её]тная оценка\\s*"
            + "[0-9]+(?:[,.][0-9]+)?"
            + ")[.!?…]*$"
    );
    private static final List<TermReplacement> TECHNICAL_TERMS = List.of(
        replacement(
            "в\\s+title\\s+и\\s+description",
            "в заголовке и описании"
        ),
        replacement(
            "в\\s+description\\s+и\\s+title",
            "в описании и заголовке"
        ),
        replacement("в\\s+title", "в заголовке"),
        replacement("в\\s+description", "в описании"),
        replacement("из\\s+title", "из заголовка"),
        replacement("из\\s+description", "из описания"),
        replacement("с(?:о)?\\s+score", "с оценкой"),
        replacement("итоговый\\s+score", "итоговая оценка"),
        replacement("product\\s+catalog", "каталог товаров"),
        replacement("legal\\s+facts?", "юридические сведения"),
        replacement("exact\\s+quote", "дословная цитата"),
        replacement("general\\s+claims?", "общие утверждения"),
        replacement("code\\s+points?", "кодовые точки"),
        replacement("long-copy", "длинный текст"),
        replacement("score", "оценка"),
        replacement("title", "заголовок"),
        replacement("description", "описание"),
        replacement("segment", "сегмент"),
        replacement("reference", "справочник"),
        replacement("context", "контекст"),
        replacement("average", "среднее"),
        replacement("field", "поле"),
        replacement("quote", "цитата"),
        replacement("catalog", "каталог"),
        replacement("product", "товар"),
        replacement("legal", "юридические сведения"),
        replacement("exact", "точное совпадение"),
        replacement("hype", "рекламное преувеличение"),
        replacement("llm", "модель"),
        replacement("claims?", "утверждение"),
        replacement("emoji", "эмодзи"),
        replacement("fomo", "страх упущенной выгоды"),
        replacement("keycap", "клавишная цифра"),
        replacement("cta", "призыв к действию"),
        replacement("exclamation", "восклицание"),
        replacement("audience", "аудитория"),
        replacement("charity", "благотворительный контекст"),
        replacement("delicate", "деликатный контекст"),
        replacement("informational", "информационный контекст"),
        replacement("health", "здоровье"),
        replacement("omission", "отсутствие"),
        replacement("positioning", "позиционирование"),
        replacement("superlative", "превосходная степень"),
        replacement("unicode", "Юникод")
    );

    private PushEvaluatorReasonLanguagePolicy() {
    }

    static boolean isRussian(String value) {
        if (value == null) {
            return false;
        }
        String textWithoutUrls = URL.matcher(value).replaceAll(" ");
        long cyrillicWords = CYRILLIC_WORD.matcher(textWithoutUrls)
            .results()
            .count();
        long latinWords = LATIN_WORD.matcher(textWithoutUrls)
            .results()
            .count();
        return cyrillicWords >= 2
            && (latinWords <= 2 || cyrillicWords >= latinWords * 2);
    }

    static boolean hasMinimumExplanationLength(String value) {
        if (value == null) {
            return false;
        }
        String textWithoutUrls = URL.matcher(value).replaceAll(" ");
        return CYRILLIC_WORD.matcher(textWithoutUrls)
            .results()
            .count() >= MINIMUM_EXPLANATION_CYRILLIC_WORDS;
    }

    static boolean hasSentenceForm(String value) {
        if (value == null) {
            return false;
        }
        String candidate = value.strip();
        if (candidate.isEmpty()) {
            return false;
        }
        if (!startsWithOpeningQuote(candidate)) {
            int firstLetter = candidate.codePoints()
                .filter(Character::isLetter)
                .findFirst()
                .orElse(-1);
            if (firstLetter != -1
                && Character.UnicodeScript.of(firstLetter)
                == Character.UnicodeScript.CYRILLIC
                && Character.isLowerCase(firstLetter)) {
                return false;
            }
        }
        int terminalIndex = candidate.length();
        while (terminalIndex > 0) {
            int codePoint = candidate.codePointBefore(terminalIndex);
            if (!isClosingDelimiter(codePoint)) {
                break;
            }
            terminalIndex -= Character.charCount(codePoint);
        }
        if (terminalIndex == 0) {
            return false;
        }
        int terminal = candidate.codePointBefore(terminalIndex);
        return terminal == '.' || terminal == '!' || terminal == '?'
            || terminal == '…';
    }

    static boolean isUseful(String value) {
        if (value == null) {
            return false;
        }
        String comparable = value.strip()
            .replaceFirst("[.!?…]+$", "")
            .toLowerCase(Locale.ROOT);
        return !NON_EXPLANATIONS.contains(comparable)
            && !STOCK_CALIBRATION_REASON.matcher(value.strip()).matches();
    }

    static String normalize(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value;
        for (TermReplacement term : TECHNICAL_TERMS) {
            normalized = term.pattern().matcher(normalized)
                .replaceAll(term.replacement());
        }
        normalized = normalized.replaceAll("\\s+", " ").strip();
        normalized = normalized.replaceAll(
            "(?iu)(?<=[.!?…])\\s+оценка(?=\\b|[=])",
            " Оценка"
        );
        normalized = capitalizeTranslatedSentenceStart(value, normalized);
        normalized = capitalizeRussianSentenceStart(normalized);
        if (normalized.isEmpty() || hasTerminalPunctuation(normalized)) {
            return normalized;
        }
        // A missing full stop does not change evaluator meaning. Repair this
        // provider representation before sentence-form validation instead of
        // spending another LLM attempt on the same otherwise valid reason.
        return normalized + ".";
    }

    private static String capitalizeTranslatedSentenceStart(
        String source,
        String normalized
    ) {
        int sourceIndex = firstLetterIndex(source);
        int normalizedIndex = firstLetterIndex(normalized);
        if (sourceIndex < 0 || normalizedIndex < 0) {
            return normalized;
        }
        int sourceLetter = source.codePointAt(sourceIndex);
        int normalizedLetter = normalized.codePointAt(normalizedIndex);
        if (Character.UnicodeScript.of(sourceLetter)
            != Character.UnicodeScript.LATIN
            || Character.UnicodeScript.of(normalizedLetter)
            != Character.UnicodeScript.CYRILLIC
            || !Character.isLowerCase(normalizedLetter)) {
            return normalized;
        }
        int titleCase = Character.toTitleCase(normalizedLetter);
        return normalized.substring(0, normalizedIndex)
            + new String(Character.toChars(titleCase))
            + normalized.substring(
                normalizedIndex + Character.charCount(normalizedLetter)
            );
    }

    private static String capitalizeRussianSentenceStart(String value) {
        if (value.isEmpty() || startsWithOpeningQuote(value)) {
            return value;
        }
        int firstLetterIndex = firstLetterIndex(value);
        if (firstLetterIndex < 0) {
            return value;
        }
        int firstLetter = value.codePointAt(firstLetterIndex);
        if (Character.UnicodeScript.of(firstLetter)
            != Character.UnicodeScript.CYRILLIC
            || !Character.isLowerCase(firstLetter)) {
            return value;
        }
        int titleCase = Character.toTitleCase(firstLetter);
        return value.substring(0, firstLetterIndex)
            + new String(Character.toChars(titleCase))
            + value.substring(
                firstLetterIndex + Character.charCount(firstLetter)
            );
    }

    private static int firstLetterIndex(String value) {
        for (int index = 0; index < value.length();) {
            int codePoint = value.codePointAt(index);
            if (Character.isLetter(codePoint)) {
                return index;
            }
            index += Character.charCount(codePoint);
        }
        return -1;
    }

    private static boolean startsWithOpeningQuote(String value) {
        int first = value.codePointAt(0);
        return first == '«' || first == '„' || first == '“'
            || first == '"' || first == '\'';
    }

    private static boolean isClosingDelimiter(int codePoint) {
        return codePoint == '»' || codePoint == '”' || codePoint == '"'
            || codePoint == '\'' || codePoint == '’' || codePoint == ')'
            || codePoint == ']' || codePoint == '}';
    }

    private static boolean hasTerminalPunctuation(String value) {
        int terminalIndex = value.length();
        while (terminalIndex > 0) {
            int codePoint = value.codePointBefore(terminalIndex);
            if (!isClosingDelimiter(codePoint)) {
                break;
            }
            terminalIndex -= Character.charCount(codePoint);
        }
        if (terminalIndex == 0) {
            return false;
        }
        int terminal = value.codePointBefore(terminalIndex);
        return terminal == '.' || terminal == '!' || terminal == '?'
            || terminal == '…';
    }

    private static TermReplacement replacement(
        String expression,
        String replacement
    ) {
        return new TermReplacement(Pattern.compile(
            "(?iu)(?<![\\p{L}\\p{N}_])(?:" + expression
                + ")(?![\\p{L}\\p{N}_])"
        ), replacement);
    }

    private record TermReplacement(Pattern pattern, String replacement) {
    }
}
