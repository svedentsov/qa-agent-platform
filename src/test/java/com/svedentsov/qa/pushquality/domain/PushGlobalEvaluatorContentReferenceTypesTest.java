package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .GlobalEvaluatorContent;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .EvaluatorSourceTrace;
import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.pushquality.domain
    .PushProfileCatalogContracts.ReferenceType.EDITORIAL_LEXICON;
import static com.svedentsov.qa.pushquality.domain
    .PushProfileCatalogContracts.ReferenceType.PRODUCT_CATALOG;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushGlobalEvaluatorContentReferenceTypesTest {

    private final ObjectMapper mapper = new ObjectMapper()
        .findAndRegisterModules();

    @Test
    void missingReferenceMetadataIsBackwardCompatibleAndNormalizesToEmpty()
        throws Exception {
        GlobalEvaluatorContent content = mapper.readValue("""
            {
              "contentVersion": "push-evaluator-template-content-v1",
              "objective": "Проверь сообщение.",
              "applicability": [],
              "violationCriteria": ["Есть нарушение."],
              "compliantCriteria": ["Нарушения нет."],
              "exclusions": [],
              "exceptions": [],
              "requiredContext": [],
              "missingContextOutcome": "NO_CONTEXT_REQUIRED",
              "examples": [],
              "rendererConfiguration": null,
              "numericRubric": null
            }
            """, GlobalEvaluatorContent.class);

        assertThat(content.requiredReferenceTypes()).isEmpty();
    }

    @Test
    void referenceMetadataIsTypedDistinctAndSerializedInEnumOrder()
        throws Exception {
        GlobalEvaluatorContent content = mapper.readValue("""
            {
              "contentVersion": "push-evaluator-template-content-v1",
              "objective": "Проверь сообщение.",
              "applicability": [],
              "violationCriteria": ["Есть нарушение."],
              "compliantCriteria": ["Нарушения нет."],
              "exclusions": [],
              "exceptions": [],
              "requiredContext": [],
              "requiredReferenceTypes": [
                "EDITORIAL_LEXICON",
                "PRODUCT_CATALOG"
              ],
              "missingContextOutcome": "NO_CONTEXT_REQUIRED",
              "examples": [],
              "rendererConfiguration": null,
              "numericRubric": null
            }
            """, GlobalEvaluatorContent.class);

        assertThat(content.requiredReferenceTypes())
            .containsExactly(EDITORIAL_LEXICON, PRODUCT_CATALOG);
        assertThat(mapper.readTree(mapper.writeValueAsBytes(content))
            .path("requiredReferenceTypes").toString())
            .isEqualTo("[\"EDITORIAL_LEXICON\",\"PRODUCT_CATALOG\"]");
    }

    @Test
    void sourceTraceIsVersionedSortedAndRejectsUnapprovedIdentifiers() {
        EvaluatorSourceTrace trace = new EvaluatorSourceTrace(
            PushGlobalEvaluatorContracts.SOURCE_TRACE_VERSION,
            java.util.List.of(
                "BRAND-021",
                "PUSH-037",
                "REMARKS-001",
                "SAMOKAT-20260825-MESSAGE-SPECIFICITY"
            ),
            java.util.List.of("b".repeat(64), "a".repeat(64)),
            "Проверяется только регистр точных упоминаний бренда.",
            "TOV_BRAND_CAPS",
            java.util.List.of("Кавычки принадлежат TOV_BRAND_QUOTES.")
        );

        assertThat(trace.sourceClauseIds())
            .containsExactly(
                "BRAND-021",
                "PUSH-037",
                "REMARKS-001",
                "SAMOKAT-20260825-MESSAGE-SPECIFICITY"
            );
        assertThat(trace.sourceDigests())
            .containsExactly("a".repeat(64), "b".repeat(64));

        assertThatThrownBy(() -> new EvaluatorSourceTrace(
            PushGlobalEvaluatorContracts.SOURCE_TRACE_VERSION,
            java.util.List.of("UNKNOWN-1"),
            java.util.List.of("a".repeat(64)),
            "Scope",
            "OWNER",
            java.util.List.of()
        )).isInstanceOf(IllegalArgumentException.class);
    }
}
