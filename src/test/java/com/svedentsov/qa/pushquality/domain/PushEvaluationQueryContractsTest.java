package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ReviewState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.StatusProjection;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PushEvaluationQueryContractsTest {

    private static final Instant NOW = Instant.parse("2026-07-28T08:00:00Z");

    @Test
    void draftIsStartableOnlyBeforeItsStrictAvailableRetentionBoundary() {
        StatusProjection available = status(SourceState.AVAILABLE, NOW.plusSeconds(1));

        assertThat(available.evaluationStarted()).isFalse();
        assertThat(available.schemaReady()).isTrue();
        assertThat(available.preflightErrors()).isEmpty();
        assertThat(available.startAllowed(NOW)).isTrue();
        assertThat(available.startAllowed()).isTrue();

        assertThat(status(SourceState.AVAILABLE, NOW).startAllowed(NOW)).isFalse();
        assertThat(status(SourceState.AVAILABLE, NOW).startAllowed()).isFalse();
        assertThat(status(SourceState.EXPIRED, NOW.plusSeconds(1)).startAllowed(NOW))
                .isFalse();
    }

    @Test
    void rowsPageEnforcesBoundedStableZeroBasedPagination() {
        RowItem first = row(1, UUID.fromString(
                "00000000-0000-0000-0000-000000000001"
        ));
        RowItem second = row(2, UUID.fromString(
                "00000000-0000-0000-0000-000000000002"
        ));

        RowsPage page = new RowsPage(
                UUID.randomUUID(),
                0,
                2,
                3,
                2,
                List.of(first, second)
        );

        assertThat(page.page()).isZero();
        assertThat(page.totalItems()).isEqualTo(3);
        assertThat(page.totalPages()).isEqualTo(2);
        assertThat(page.items()).extracting(RowItem::rowNumber)
                .containsExactly(1, 2);

        assertThatThrownBy(() -> new RowsPage(
                page.runId(),
                -1,
                2,
                0,
                0,
                List.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RowsPage(
                page.runId(),
                0,
                201,
                0,
                0,
                List.of()
        )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RowsPage(
                page.runId(),
                0,
                2,
                2,
                1,
                List.of(second, first)
        )).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("stable");
    }

    @Test
    void publicRowItemHasNoRawIdentityContentHashOrLocatorField() {
        Set<String> componentNames = Arrays.stream(RowItem.class.getRecordComponents())
                .map(RecordComponent::getName)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(componentNames)
                .doesNotContain(
                        "userId",
                        "userIdHmac",
                        "maskedUserId",
                        "content",
                        "contentHash",
                        "sourceArtifactUri",
                        "encryptedArtifactLocator",
                        "artifactLocator",
                        "ownerId"
                );
    }

    @Test
    void semanticClusterMarkerRequiresARealMultiRowCluster() {
        UUID clusterId = UUID.randomUUID();

        assertThat(clusteredRow(clusterId, 2, true))
                .extracting(
                        RowItem::clusterId,
                        RowItem::clusterSize,
                        RowItem::semanticNearDuplicate
                )
                .containsExactly(clusterId, 2, true);
        assertThatThrownBy(() -> clusteredRow(null, 2, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("clusterId");
        assertThatThrownBy(() -> clusteredRow(clusterId, 1, true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("near-duplicate");
    }

    private static StatusProjection status(
            SourceState sourceState,
            Instant retentionDeadline
    ) {
        return new StatusProjection(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "a".repeat(64),
                null,
                sourceState,
                retentionDeadline,
                new Preflight(
                        PreflightStatus.READY,
                        "UTF-8",
                        ",",
                        List.of("user_id", "title", "description"),
                        2,
                        20,
                        InputSchemaSnapshot.v2(),
                        List.of()
                ),
                RunStatus.UPLOADED,
                0,
                2,
                0,
                0,
                null,
                null,
                0,
                RunType.INITIAL,
                null,
                null,
                0,
                NOW.minusSeconds(1),
                NOW.minusSeconds(1),
                null,
                NOW.minusSeconds(1),
                null,
                null,
                null,
                List.of(),
                NOW,
                null,
                "audit.csv",
                null
        );
    }

    private static RowItem row(int rowNumber, UUID rowId) {
        return new RowItem(
                rowId,
                rowNumber,
                null,
                null,
                null,
                null,
                false,
                SemanticState.NOT_REQUESTED,
                ReviewState.UNREVIEWED,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                0,
                0,
                null,
                null,
                null,
                null,
                NOW
        );
    }

    private static RowItem clusteredRow(
            UUID clusterId,
            int clusterSize,
            boolean semanticNearDuplicate
    ) {
        return new RowItem(
                UUID.randomUUID(),
                1,
                null,
                null,
                null,
                null,
                false,
                clusterId,
                clusterSize,
                semanticNearDuplicate,
                SemanticState.NOT_REQUESTED,
                ReviewState.UNREVIEWED,
                SourceState.AVAILABLE,
                ContentVisibility.AVAILABLE,
                0,
                0,
                null,
                null,
                null,
                null,
                NOW
        );
    }
}
