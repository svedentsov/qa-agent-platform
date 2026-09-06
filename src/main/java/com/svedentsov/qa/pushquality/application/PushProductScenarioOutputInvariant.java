package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts.ReferenceType;
import com.svedentsov.qa.pushquality.domain.PushSemanticOutputContracts.ConfigurableEvaluatorScoreResult;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.ConfigurableEvaluatorItem;
import com.svedentsov.qa.pushquality.domain.PushSemanticPromptContracts.EvaluatorReferenceContentState;

import java.math.BigDecimal;

/**
 * Rejects internally contradictory product-scenario scores before persistence.
 *
 * <p>The provider only sees a bounded exact reference selection. When that
 * selection is available but has no exact product match, the reference cannot
 * prove a contradiction with the product scenario described in the message.
 * Missing reference coverage must therefore not reduce the compliance score.</p>
 */
final class PushProductScenarioOutputInvariant {

    static final String DIAGNOSTIC =
        "CONFIGURABLE_EVALUATOR_PRODUCT_SCENARIO_EMPTY_CATALOG_MISMATCH";
    private static final String RULE = "TOV_PRODUCT_SCENARIO_FIT";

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
        return result.score().compareTo(BigDecimal.ONE) == 0
            ? null
            : DIAGNOSTIC;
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
