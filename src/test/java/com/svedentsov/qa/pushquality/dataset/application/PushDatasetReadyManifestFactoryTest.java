package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ManifestItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.PublishRequest;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.AdjudicationState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemLifecycle;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ItemState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.LabelStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewPolicy;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetReadinessPolicy.ReviewState;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushDatasetReadyManifestFactoryTest {

    private static final UUID CANONICAL_DATASET_ID = UUID.fromString(
        "00000000-0000-0000-0000-0000000000d1"
    );
    private final PushDatasetReadyManifestFactory factory =
        new PushDatasetReadyManifestFactory(new ObjectMapper());
    private final VersionedSubjectSchema schema =
        new PushMessageEvaluatorDatasetSubjectAdapter().subjectSchema();
    private final ReviewPolicy policy = new ReviewPolicy(
        false,
        Set.of("PASS"),
        Map.of()
    );

    @Test
    void createsAHashFromCanonicalItemOrderAndSafeCoordinatesOnly() {
        ItemState second = reviewed(
            UUID.fromString("00000000-0000-0000-0000-000000000002")
        );
        ItemState first = reviewed(
            UUID.fromString("00000000-0000-0000-0000-000000000001")
        );

        var left = factory.prepare(request(List.of(second, first)));
        var right = factory.prepare(request(List.of(first, second)));

        assertThat(left.items()).extracting(ManifestItem::itemId)
            .containsExactly(first.itemId(), second.itemId());
        assertThat(left.items()).extracting(ManifestItem::ordinal)
            .containsExactly(1, 2);
        assertThat(left.manifestSha256()).isEqualTo(right.manifestSha256());
        assertThat(left.manifestSha256()).matches("[0-9a-f]{64}");
    }

    @Test
    void refusesToBuildAReadyManifestWhilePreflightHasAGap() {
        ItemState unlabeled = new ItemState(
            UUID.randomUUID(),
            UUID.randomUUID(),
            1,
            ItemLifecycle.ACTIVE,
            LabelStatus.UNLABELED,
            ReviewState.PENDING,
            AdjudicationState.NOT_REQUIRED,
            null,
            null,
            null,
            true,
            true,
            true,
            true,
            Set.of("PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );

        assertThatThrownBy(() -> factory.prepare(request(List.of(unlabeled))))
            .hasMessage("PUSH_DATASET_NOT_READY");
    }

    private PublishRequest request(List<ItemState> items) {
        return new PublishRequest(
            UUID.randomUUID(),
            UUID.randomUUID(),
            CANONICAL_DATASET_ID,
            UUID.randomUUID(),
            3,
            DatasetPurpose.REGRESSION,
            schema.subjectType(),
            schema.adapterVersion(),
            schema.inputSchema(),
            schema.expectedOutputSchema(),
            schema.oracleSchema(),
            schema.metricSet(),
            "review-policy-v1",
            "coverage-policy-v1",
            null,
            Map.of(),
            Map.of(),
            policy,
            items,
            "publisher",
            Instant.parse("2026-09-23T00:00:00Z")
        );
    }

    private static ItemState reviewed(UUID itemId) {
        return new ItemState(
            itemId,
            UUID.randomUUID(),
            3,
            ItemLifecycle.ACTIVE,
            LabelStatus.REVIEWED,
            ReviewState.APPROVED,
            AdjudicationState.NOT_REQUIRED,
            "labeler",
            "reviewer",
            null,
            true,
            true,
            true,
            true,
            Set.of("PASS"),
            "a".repeat(64),
            "b".repeat(64),
            "c".repeat(64)
        );
    }
}
