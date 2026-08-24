package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
    .StartRequest;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationCampaignContextTest {

    @Test
    void normalizesAnOptionalBoundedCampaignContext() {
        StartRequest request = request("  Три отправки за семь дней  ");

        assertThat(request.campaignContext())
            .isEqualTo("Три отправки за семь дней");
        assertThat(request(null).campaignContext()).isNull();
        assertThat(request("   ").campaignContext()).isNull();
    }

    @Test
    void rejectsCampaignContextBeyondTheRunSnapshotBoundary() {
        assertThatThrownBy(() -> request("я".repeat(2_001)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("campaignContext exceeds 2000 characters");
    }

    private static StartRequest request(String campaignContext) {
        return new StartRequest(
            UUID.randomUUID(),
            campaignContext
        );
    }
}
