package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetEtagTest {

    @Test
    void usesOneStrongAggregateEtagFormatForEveryTemporalMutation() {
        assertThat(PushDatasetEtag.forRevision(19))
            .isEqualTo("\"push-dataset-19\"");
        assertThat(PushDatasetEtag.requireRevision("\"push-dataset-19\""))
            .isEqualTo(19);
    }

    @Test
    void rejectsMissingWeakAndItemScopedTokens() {
        assertThatThrownBy(() -> PushDatasetEtag.requireRevision(null))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_IF_MATCH_REQUIRED");
        assertThatThrownBy(() -> PushDatasetEtag.requireRevision("W/\"push-dataset-2\""))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_IF_MATCH_INVALID");
        assertThatThrownBy(() -> PushDatasetEtag.requireRevision("\"push-dataset-item-2\""))
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("PUSH_DATASET_IF_MATCH_INVALID");
    }
}
