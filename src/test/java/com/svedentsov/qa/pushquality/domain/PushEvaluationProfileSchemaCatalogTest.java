package com.svedentsov.qa.pushquality.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationProfileSchemaCatalogTest {

    @Test
    void exposesCurrentV2AndKeepsHistoricalV1Managed() {
        var definition = PushEvaluationProfileSchemaCatalog.require(
                PushEvaluationProfileSchemaCatalog.CURRENT
        );

        assertThat(definition.schemaVersion()).isEqualTo(
                "push-evaluation-profile-v2"
        );
        assertThat(definition.managed()).isTrue();
        assertThat(PushEvaluationProfileSchemaCatalog.find(
                PushEvaluationProfileSchemaCatalog.CURRENT
        )).contains(definition);
        assertThat(PushEvaluationProfileSchemaCatalog.managed(
                PushEvaluationProfileSchemaCatalog.CURRENT
        )).isTrue();
        assertThat(PushEvaluationProfileSchemaCatalog.require(
                PushEvaluationProfileSchemaCatalog.HISTORICAL
        ).schemaVersion()).isEqualTo("push-evaluation-profile-v1");
    }

    @Test
    void rejectsHistoricalAndUnknownSchemasInsteadOfReactivatingThem() {
        for (String retired : new String[]{
                "push-evaluation-profile-v3",
                "push-evaluation-profile-v4",
                "push-evaluation-profile-v999"
        }) {
            assertThat(PushEvaluationProfileSchemaCatalog.find(retired))
                    .isEmpty();
            assertThat(PushEvaluationProfileSchemaCatalog.managed(retired))
                    .isFalse();
            assertThatThrownBy(() ->
                    PushEvaluationProfileSchemaCatalog.require(retired))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("Unsupported profile schema version");
        }
    }

    @Test
    void nullOrBlankSchemaFailsClosed() {
        assertThat(PushEvaluationProfileSchemaCatalog.find(null)).isEmpty();
        assertThat(PushEvaluationProfileSchemaCatalog.find(" ")).isEmpty();
        assertThatThrownBy(() ->
                PushEvaluationProfileSchemaCatalog.require(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unsupported profile schema version");
    }
}
