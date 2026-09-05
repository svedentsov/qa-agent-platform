package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts
    .ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts
    .ConfigurableEvaluatorItem;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Guards only audited, unambiguous contradictions in the specificity table.
 *
 * <p>Semantic strength and ambiguity remain model-owned. A cue alone is not
 * enough: the source must also contain a clear product/category theme, and the
 * authored reason must explicitly claim that all specific classes are absent.
 * This deliberately narrow contract catches the observed false negatives
 * without promoting vague messages or rejecting a model that acknowledged a
 * cue but lowered the score for another reason.</p>
 */
final class PushMessageSpecificityDecisionTableInvariant {

    static final String DIAGNOSTIC =
        "SPECIFICITY_CLOSED_TABLE_MISMATCH";

    private static final String RULE = "TOV_MESSAGE_SPECIFICITY";
    private static final BigDecimal CUE_PRESENT_FLOOR =
        new BigDecimal("0.75");
    private static final Pattern CLEAR_THEME = Pattern.compile(
        "\\b(?:овощ|фрукт|яблок|груш|банан|мяс|птиц|филе|котлет|"
            + "наггетс|индейк|десерт|морожен|сорбет|торт|пирожн|"
            + "круассан|шоколад|конфет|батончик|вод|снек|чипс|"
            + "газиров|продукт|напит|хозтовар|тряпк|губк|"
            + "ингредиент|блюд|кофе|меню|перекус)\\p{L}*\\b",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern UNAMBIGUOUS_CUE = Pattern.compile(
        "(?:\\bчто\\s+чаще\\s+выбира\\p{L}*\\b"
            + "|\\bчаще\\s+выбира\\p{L}*\\b"
            + "|\\bне\\s+забуд\\p{L}*\\b"
            + "|\\bдаже\\s+если\\b"
            + "|\\bчтобы\\s+(?:не\\s+)?\\p{L}+"
            + "|\\b(?:доставк|привез|привоз)\\p{L}*\\b"
            + "|\\bк\\s+заказу\\b"
            + "|\\bуже\\s+в\\s+приложени\\p{L}*\\b"
            + "|\\b(?:нет\\s+добавленн\\p{L}*\\s+сахар\\p{L}*"
            + "|без\\s+сахар\\p{L}*)\\b"
            + "|\\b(?:поддержива|укрепля|снижа)\\p{L}*\\b"
            + "|\\bиз\\s+индейк\\p{L}*\\b"
            + "|\\bпо\\s+рецепту\\b"
            + "|\\b(?:к\\s+(?:чаю|столу)|на\\s+ужин\\p{L}*|"
            + "под\\s+кино)\\b"
            + "|\\bдля\\s+(?:[а-яё]+\\s+){0,2}"
            + "(?:меню|завтрак|обед|ужин|перекус|утр|готовк|"
            + "жарк|грил)\\p{L}*\\b)",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern CLAIMS_ALL_CUES_ABSENT = Pattern.compile(
        "(?:все\\s+(?:содержательн\\p{L}*\\s+)?признак\\p{L}*\\s+"
            + "отсутству\\p{L}*"
            + "|назван\\p{L}*\\s+только\\s+(?:предмет|категори))",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );

    private PushMessageSpecificityDecisionTableInvariant() {
    }

    static String violation(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!RULE.equals(result.ruleCode().name())
            || result.score().compareTo(CUE_PRESENT_FLOOR) >= 0) {
            return null;
        }
        String source = String.join(
            "\n",
            Objects.toString(item.content().title(), ""),
            Objects.toString(item.content().description(), "")
        );
        return CLEAR_THEME.matcher(source).find()
            && UNAMBIGUOUS_CUE.matcher(source).find()
            && CLAIMS_ALL_CUES_ABSENT.matcher(result.reason()).find()
            ? DIAGNOSTIC
            : null;
    }
}
