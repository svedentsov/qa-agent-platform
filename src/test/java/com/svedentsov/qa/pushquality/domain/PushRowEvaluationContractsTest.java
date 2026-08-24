package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts
        .SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .EvaluationMode;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts
        .Request;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushRowEvaluationContractsTest {

    @Test
    void sameContentRejectsEditedFieldsAndRedactsReason() {
        assertThatThrownBy(() -> new Request(
                EvaluationMode.SAME_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "must not be present",
                null,
                null,
                null,
                "Audit reason"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(
                        "SAME_CONTENT must not contain edited content"
                );

        Request valid = new Request(
                EvaluationMode.SAME_CONTENT,
                SemanticCachePolicy.BYPASS,
                null,
                null,
                null,
                null,
                "  Repeat after rule review  "
        );

        assertThat(valid.reason()).isEqualTo("Repeat after rule review");
        assertThat(valid.editedContent()).isNull();
        assertThat(valid.toString())
                .doesNotContain("Repeat after rule review")
                .contains("reason=[REDACTED]");
    }

    @Test
    void editedContentRequiresBothNonBlankFields() {
        assertThatThrownBy(() -> new Request(
                EvaluationMode.EDITED_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "Title",
                " ",
                "Insight",
                "Insight description",
                "Manual correction"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("description is required");

        Request valid = new Request(
                EvaluationMode.EDITED_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "Corrected title",
                "Corrected description",
                "Corrected insight",
                "Corrected insight description",
                "Manual correction"
        );

        assertThat(valid.editedContent().title())
                .isEqualTo("Corrected title");
        assertThat(valid.editedContent().description())
                .isEqualTo("Corrected description");
    }

    @Test
    void rejectsControlCharactersAndUnboundedReason() {
        assertThatThrownBy(() -> new Request(
                EvaluationMode.EDITED_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                "Invalid\u0000title",
                "Description",
                "Insight",
                "Insight description",
                "Manual correction"
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("title is invalid");

        assertThatThrownBy(() -> new Request(
                EvaluationMode.SAME_CONTENT,
                SemanticCachePolicy.ALLOW_REUSE,
                null,
                null,
                null,
                null,
                "r".repeat(501)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("reason is invalid");
    }
}
