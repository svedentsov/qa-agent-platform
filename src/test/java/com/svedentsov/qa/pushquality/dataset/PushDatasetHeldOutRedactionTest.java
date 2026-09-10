package com.svedentsov.qa.pushquality.dataset;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Decision;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.PushInput;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.Prediction;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.ItemStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.TestRunItem;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PushDatasetHeldOutRedactionTest {

    @Test
    void removesPredictionsAndErrorsButKeepsSafeProgressFields() {
        UUID itemId = UUID.randomUUID();
        UUID operationalRowId = UUID.randomUUID();
        TestRunItem item = new TestRunItem(
            itemId, operationalRowId, 1, "Hidden oracle item",
            new PushInput("Title", "Body", "ru-RU", "IOS", "SERVICE"),
            ItemStatus.FAILED,
            Map.of("READABILITY", new Prediction(
                itemId, Decision.BLOCK, 0.2, List.of("SECRET_EXPECTATION")
            )),
            Map.of("READABILITY", new com.svedentsov.qa.pushquality.dataset
                .domain.PushDatasetQualityContracts.QualityMetrics(
                1, 0, 1, 0, 0, 0, 0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.5, 0.0, 0.0
            )),
            "ORACLE_REVEALING_ERROR", false,
            Instant.parse("2026-08-16T10:00:00Z"),
            Instant.parse("2026-08-16T10:00:01Z")
        );

        TestRunItem redacted = item.redact();

        assertThat(redacted.itemId()).isEqualTo(itemId);
        assertThat(redacted.operationalRowId()).isNull();
        assertThat(redacted.input()).isEqualTo(item.input());
        assertThat(redacted.status()).isEqualTo(ItemStatus.FAILED);
        assertThat(redacted.predictions()).isEmpty();
        assertThat(redacted.quality()).isEmpty();
        assertThat(redacted.errorCode()).isNull();
        assertThat(redacted.detailsRedacted()).isTrue();
    }
}
