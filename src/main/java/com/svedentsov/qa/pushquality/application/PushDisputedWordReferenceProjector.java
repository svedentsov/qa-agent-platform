package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.PushSemanticTaskOutput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorTaskInput;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.SemanticTaskInput;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Enforces the immutable dictionary scope of {@code TOV_DISPUTED_WORD}.
 *
 * <p>The provider may still speculate about an ordinary foreign-looking word.
 * A violation, however, is possible only when one of the exact entries exposed
 * by the published editorial-lexicon binding occurs in the message. When the
 * pinned reference is available and none of its selected terms occurs, the
 * deterministic result is full compliance. The provider exchange remains in
 * the attempt evidence while the persisted score cannot escape its reference
 * boundary.</p>
 */
final class PushDisputedWordReferenceProjector {

    private static final String RULE = "TOV_DISPUTED_WORD";
    private static final String COMPLIANT_REASON =
        "Спорные термины из опубликованного словаря в сообщении не обнаружены.";

    private PushDisputedWordReferenceProjector() {
    }

    static PushSemanticTaskOutput project(
        SemanticTaskInput input,
        PushSemanticTaskOutput output
    ) {
        if (!(input instanceof ConfigurableEvaluatorTaskInput evaluator)
            || !(output instanceof ConfigurableEvaluatorScoreOutput numeric)) {
            return output;
        }
        Map<String, ConfigurableEvaluatorItem> items = new HashMap<>();
        evaluator.items().forEach(item -> items.put(item.itemRef(), item));
        boolean[] projected = {false};
        List<ConfigurableEvaluatorScoreResult> results = numeric.results()
            .stream()
            .map(result -> project(items.get(result.itemRef()), result, projected))
            .toList();
        if (!projected[0]) {
            return output;
        }
        return new ConfigurableEvaluatorScoreOutput(
            numeric.schemaVersion(),
            numeric.evaluatorGroup(),
            numeric.evaluatorVersion(),
            results
        );
    }

    private static ConfigurableEvaluatorScoreResult project(
        ConfigurableEvaluatorItem item,
        ConfigurableEvaluatorScoreResult result,
        boolean[] projected
    ) {
        if (!RULE.equals(result.ruleCode().name())
            || item == null
            || !hasAvailableLexiconWithoutSelectedTerm(item)) {
            return result;
        }
        projected[0] = true;
        return new ConfigurableEvaluatorScoreResult(
            result.itemRef(),
            result.contentHash(),
            result.ruleCode(),
            BigDecimal.ONE,
            COMPLIANT_REASON,
            List.of()
        );
    }

    private static boolean hasAvailableLexiconWithoutSelectedTerm(
        ConfigurableEvaluatorItem item
    ) {
        var lexicons = item.referenceMaterials().stream()
            .filter(material -> material.type() == ReferenceType.EDITORIAL_LEXICON)
            .filter(material -> material.contentState()
                == EvaluatorReferenceContentState.AVAILABLE)
            .toList();
        if (lexicons.isEmpty()) {
            return false;
        }
        String searchable = normalize(
            item.content().title() + "\n" + item.content().description()
        );
        return lexicons.stream()
            .flatMap(material -> material.entries().stream())
            .map(entry -> normalize(entry.term()))
            .noneMatch(searchable::contains);
    }

    private static String normalize(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC)
            .toLowerCase(Locale.ROOT);
    }
}
