package com.svedentsov.qa.pushquality.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts
        .InputVariable;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts
        .ReferenceType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluatorInputVariableTest {

    @Test
    void projectReferencePinsNewTypesAndExactPublishedVersionIds() {
        List<ReferenceType> types = List.of(
                ReferenceType.LEGAL_REFERENCE,
                ReferenceType.PRODUCT_CATALOG
        );
        for (int index = 0; index < types.size(); index++) {
            ReferenceType type = types.get(index);
            UUID versionId = UUID.fromString(
                    "20000000-0000-0000-0000-00000000000" + (index + 1)
            );
            var input = new InputVariable(
                    type.name().toLowerCase(),
                    InputSource.PROJECT_REFERENCE,
                    true,
                    type,
                    versionId
            );

            assertThat(input.referenceType()).isEqualTo(type);
            assertThat(input.referenceVersionId()).isEqualTo(versionId);
        }
        assertThatThrownBy(() -> new InputVariable(
                "brand_dictionary",
                InputSource.PROJECT_REFERENCE,
                true
        )).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("referenceType");
    }

    @Test
    void nonReferenceInputCannotHideDictionaryCoordinates() {
        assertThatThrownBy(() -> new InputVariable(
                "title",
                InputSource.TITLE,
                true,
                ReferenceType.BRAND_DICTIONARY,
                UUID.randomUUID()
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Only a project reference input");
    }

    @Test
    void dictionaryCoordinatesAreAbsentFromOtherInputSources()
            throws Exception {
        String json = new ObjectMapper().writeValueAsString(
                new InputVariable("title", InputSource.TITLE, true)
        );

        assertThat(json)
                .doesNotContain("referenceType", "referenceVersionId");
    }
}
