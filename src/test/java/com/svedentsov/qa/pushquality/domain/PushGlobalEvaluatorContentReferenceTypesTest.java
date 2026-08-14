package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushGlobalEvaluatorContracts
    .GlobalEvaluatorContent;
import org.junit.jupiter.api.Test;

import static com.svedentsov.qa.pushquality.domain
    .PushProfileCatalogContracts.ReferenceType.EDITORIAL_LEXICON;
import static com.svedentsov.qa.pushquality.domain
    .PushProfileCatalogContracts.ReferenceType.PRODUCT_CATALOG;
import static org.assertj.core.api.Assertions.assertThat;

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
}
