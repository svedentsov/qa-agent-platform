package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rejects internally contradictory product-scenario scores before persistence.
 *
 * <p>The provider only sees a bounded exact reference selection. When that
 * selection is available but has no exact product match, it cannot prove a
 * scenario. A full score is then valid only for the canonical no-scenario
 * branch, and strong scenario cues prevent that branch from being asserted
 * over an observable scenario.</p>
 */
final class PushProductScenarioOutputInvariant {

    static final String DIAGNOSTIC =
        "CONFIGURABLE_EVALUATOR_PRODUCT_SCENARIO_EMPTY_CATALOG_MISMATCH";
    private static final String RULE = "TOV_PRODUCT_SCENARIO_FIT";
    private static final String NO_SCENARIO_REASON =
        "Сценариев использования продукта в сообщении нет.";
    private static final BigDecimal UNVERIFIED_SCORE =
        new BigDecimal("0.5");
    private static final String PURPOSE_CUE_GROUP = "scenarioPurpose";
    private static final Pattern STRONG_SCENARIO_CUE = Pattern.compile(
        "(?:\\bподход(?:ит|ят|ящ\\p{L}*)\\s+для\\b"
            + "|\\b(?:приготов(?:ьте|ить|им|лю)|"
            + "подава(?:йте|ть)|подай(?:те)?)\\b"
            + "|\\bготов\\p{L}*\\s+к\\s+"
            + "(?:подач|употреблен)\\p{L}*\\b"
            + "|(?<" + PURPOSE_CUE_GROUP + ">"
            + "\\bдля\\s+(?:завтрак(?:а|ов|у|ом|е)?"
            + "|обед(?:а|ов|у|ом|е)?"
            + "|ужин(?:а|ов|у|ом|е)?"
            + "|перекус(?:а|ов|у|ом|е)?"
            + "|грил(?:я|е|ем)?"
            + "|жарк(?:и|у|ой|е)?"
            + "|суп(?:а|ов|у|ом|е)?)\\b))",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );
    private static final Pattern NON_PRODUCT_PURPOSE_OWNER = Pattern.compile(
        "\\b(?:достав\\p{L}*|заказ\\p{L}*|самовывоз\\p{L}*|"
            + "получени\\p{L}*|привез\\p{L}*|привоз\\p{L}*)\\s*$",
        Pattern.CASE_INSENSITIVE
            | Pattern.UNICODE_CASE
            | Pattern.UNICODE_CHARACTER_CLASS
    );

    private PushProductScenarioOutputInvariant() {
    }

    static String violation(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result
    ) {
        if (!RULE.equals(result.ruleCode().name())
            || !hasAvailableProductCatalogWithoutExactMatch(item)) {
            return null;
        }
        if (result.score().compareTo(BigDecimal.ONE) == 0) {
            String source = String.join(
                "\n",
                Objects.toString(item.content().title(), ""),
                Objects.toString(item.content().description(), "")
            ).toLowerCase(Locale.ROOT);
            if (!NO_SCENARIO_REASON.equals(result.reason().strip())
                || hasStrongProductScenarioCue(source)) {
                return DIAGNOSTIC;
            }
            return null;
        }
        return result.score().compareTo(UNVERIFIED_SCORE) == 0
            ? null
            : DIAGNOSTIC;
    }

    private static boolean hasStrongProductScenarioCue(String source) {
        Matcher matcher = STRONG_SCENARIO_CUE.matcher(source);
        while (matcher.find()) {
            if (matcher.group(PURPOSE_CUE_GROUP) == null) {
                return true;
            }
            String cuePrefix = source.substring(
                0,
                matcher.start(PURPOSE_CUE_GROUP)
            );
            if (!NON_PRODUCT_PURPOSE_OWNER.matcher(cuePrefix).find()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAvailableProductCatalogWithoutExactMatch(
        ConfigurableEvaluatorItem item
    ) {
        var productMaterials = item.referenceMaterials().stream()
            .filter(material -> material.type() == ReferenceType.PRODUCT_CATALOG)
            .filter(material -> material.contentState()
                == EvaluatorReferenceContentState.AVAILABLE)
            .toList();
        return !productMaterials.isEmpty()
            && productMaterials.stream().noneMatch(
                material -> material.matchedEntryCount() > 0
            );
    }
}
