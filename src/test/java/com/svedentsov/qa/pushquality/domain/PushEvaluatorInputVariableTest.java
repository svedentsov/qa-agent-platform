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
                .doesNotContain(
                    "referenceType",
                    "referenceVersionId",
                    "referenceEntryIds"
                );
    }

    @Test
    void typedCampaignContextPinsSchemaAndRequiredJsonPointers() {
        var input = InputVariable.typedCampaignContext(
            "campaign_context",
            true,
            List.of("/facts", "/delivery/minimumMinutes")
        );

        assertThat(input.inputSchemaVersion())
            .isEqualTo(PushCampaignContextContracts.CURRENT_VERSION);
        assertThat(input.requiredJsonPointers())
            .containsExactly("/delivery/minimumMinutes", "/facts");

        assertThatThrownBy(() -> new InputVariable(
            "title",
            InputSource.TITLE,
            true,
            null,
            null,
            PushCampaignContextContracts.CURRENT_VERSION,
            List.of("/facts")
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Only campaign context");
    }

    @Test
    void projectReferenceAcceptsReviewedLexiconSliceAndRejectsDuplicates() {
        UUID first = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );
        UUID second = UUID.fromString(
            "30000000-0000-0000-0000-000000000002"
        );
        UUID third = UUID.fromString(
            "30000000-0000-0000-0000-000000000003"
        );
        UUID fourth = UUID.fromString(
            "30000000-0000-0000-0000-000000000004"
        );
        UUID fifth = UUID.fromString(
            "30000000-0000-0000-0000-000000000005"
        );
        var input = InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            UUID.fromString("20000000-0000-0000-0000-000000000001"),
            List.of(fifth, second, fourth, first, third)
        );

        assertThat(input.referenceEntryIds())
            .containsExactly(first, second, third, fourth, fifth);
        assertThatThrownBy(() -> InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            UUID.randomUUID(),
            List.of(first, first)
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("entry selection");
        var tooMany = java.util.stream.Stream.generate(UUID::randomUUID)
            .limit(PushEvaluatorPromptContracts
                .MAX_REFERENCE_ENTRY_SELECTION + 1L)
            .toList();
        assertThatThrownBy(() -> InputVariable.selectedProjectReference(
            "legal_reference",
            true,
            ReferenceType.LEGAL_REFERENCE,
            UUID.randomUUID(),
            tooMany
        )).isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("entry selection");
    }
}
