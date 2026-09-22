package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetCatalogContracts.Entry;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetPort;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenDatasetService;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushDatasetCatalogServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "7e510000-0000-4000-8000-000000000001"
    );
    private static final UUID ORDINARY = UUID.fromString(
        "7e510000-0000-4000-8000-000000000002"
    );
    private static final UUID MATERIALIZED = UUID.fromString(
        "7e510000-0000-4000-8000-000000000003"
    );
    private static final UUID GOLDEN = UUID.fromString(
        "7e510000-0000-4000-8000-000000000004"
    );
    private static final Instant NOW = Instant.parse("2026-09-22T12:00:00Z");

    @Test
    void emitsEveryGoldenAggregateOnceWithItsAggregateIdOnly() {
        PushDatasetService datasets = mock(PushDatasetService.class);
        PushGoldenDatasetService goldenDatasets = mock(
            PushGoldenDatasetService.class
        );
        when(datasets.list(PROJECT)).thenReturn(Flux.just(
            dataset(ORDINARY, "Ordinary"),
            dataset(MATERIALIZED, "Implementation detail")
        ));
        PushDatasetReadService temporalReads = mock(PushDatasetReadService.class);
        when(temporalReads.catalog(PROJECT)).thenReturn(Mono.just(
            new PushDatasetReadService.Catalog(PROJECT, List.of())
        ));
        when(goldenDatasets.currentCatalog(PROJECT)).thenReturn(Mono.just(
            new PushGoldenDatasetService.CurrentCatalog(
                null, List.of(goldenAggregate())
            )
        ));
        when(goldenDatasets.allBackingDatasetIds(PROJECT)).thenReturn(
            Mono.just(Set.of(GOLDEN, MATERIALIZED))
        );

        PushDatasetCatalogService service = new PushDatasetCatalogService(
            datasets, temporalReads, goldenDatasets, subjects()
        );

        StepVerifier.create(service.list(PROJECT))
            .assertNext(catalog -> {
                assertThat(catalog.datasets()).extracting(Entry::id)
                    .containsExactlyInAnyOrder(ORDINARY, GOLDEN)
                    .doesNotContain(MATERIALIZED);
                Entry golden = catalog.datasets().stream()
                    .filter(value -> value.id().equals(GOLDEN))
                    .findFirst()
                    .orElseThrow();
                assertThat(golden.golden()).isNotNull();
                assertThat(golden.golden().materialized()).isTrue();
                assertThat(golden.golden().published()).isFalse();
                assertThat(golden.golden().evaluatorCode())
                    .isEqualTo("TOV_LETTER_YO");
                assertThat(golden.golden().anchorEvaluatorVersionNumber())
                    .isEqualTo(4);
                assertThat(golden.golden().lifecycleStage())
                    .isEqualTo("LABELING");
                assertThat(golden.golden().sourceItemCount()).isEqualTo(600);
                assertThat(golden.golden().labeledItemCount()).isEqualTo(420);
                assertThat(golden.golden().readinessReady()).isFalse();
                assertThat(catalog.datasets()).allSatisfy(entry -> {
                    assertThat(entry.subject().subjectType()).isEqualTo(
                        PushMessageEvaluatorDatasetSubjectAdapter.SUBJECT_TYPE
                    );
                    assertThat(entry.subject().adapterVersion()).isEqualTo(1);
                });
            })
            .verifyComplete();
    }

    @Test
    void catalogProjectsPersistedHeldOutIdentityAndKeepsLegacyRowsNull() {
        PushDatasetService datasets = mock(PushDatasetService.class);
        PushDatasetReadService temporalReads = mock(PushDatasetReadService.class);
        PushGoldenDatasetService goldenDatasets = mock(
            PushGoldenDatasetService.class
        );
        UUID anchorId = UUID.fromString(
            "7e510000-0000-4000-8000-000000000009"
        );
        when(datasets.list(PROJECT)).thenReturn(Flux.just(
            new Dataset(
                ORDINARY, PROJECT, "Held out", "",
                DatasetPurpose.HELD_OUT, DatasetStatus.ACTIVE, 2, 1, 1,
                NOW, NOW
            ),
            new Dataset(
                MATERIALIZED, PROJECT, "Legacy held out", "",
                DatasetPurpose.HELD_OUT, DatasetStatus.ACTIVE, 1, 0, 0,
                NOW, NOW
            )
        ));
        when(temporalReads.catalog(PROJECT)).thenReturn(Mono.just(
            new PushDatasetReadService.Catalog(PROJECT, List.of(
                new PushDatasetReadService.CatalogEntry(
                    ORDINARY, 2, "HELD_OUT_1", "Held out", "HELD_OUT",
                    "ACTIVE", 1, NOW, "TOV_LETTER_YO", anchorId
                )
            ))
        ));
        when(goldenDatasets.currentCatalog(PROJECT)).thenReturn(Mono.just(
            new PushGoldenDatasetService.CurrentCatalog(null, List.of())
        ));
        when(goldenDatasets.allBackingDatasetIds(PROJECT)).thenReturn(
            Mono.just(Set.of())
        );

        PushDatasetCatalogService service = new PushDatasetCatalogService(
            datasets, temporalReads, goldenDatasets, subjects()
        );

        StepVerifier.create(service.list(PROJECT))
            .assertNext(catalog -> {
                Entry heldOut = catalog.datasets().stream()
                    .filter(value -> value.id().equals(ORDINARY))
                    .findFirst().orElseThrow();
                assertThat(heldOut.targetEvaluatorCode())
                    .isEqualTo("TOV_LETTER_YO");
                assertThat(heldOut.anchorEvaluatorVersionId()).isEqualTo(anchorId);
                Entry legacy = catalog.datasets().stream()
                    .filter(value -> value.id().equals(MATERIALIZED))
                    .findFirst().orElseThrow();
                assertThat(legacy.targetEvaluatorCode()).isNull();
                assertThat(legacy.anchorEvaluatorVersionId()).isNull();
            })
            .verifyComplete();
    }

    private static Dataset dataset(UUID id, String name) {
        return new Dataset(
            id, PROJECT, name, "", DatasetPurpose.REGRESSION,
            DatasetStatus.ACTIVE, 1, 0, 0, NOW, NOW
        );
    }

    private static VersionedDatasetSubjectAdapterRegistry subjects() {
        return new VersionedDatasetSubjectAdapterRegistry(List.of(
            new PushMessageEvaluatorDatasetSubjectAdapter()
        ));
    }

    private static PushGoldenDatasetPort.DatasetSummary goldenAggregate() {
        return new PushGoldenDatasetPort.DatasetSummary(
            GOLDEN,
            UUID.fromString("7e510000-0000-4000-8000-000000000005"),
            UUID.fromString("7e510000-0000-4000-8000-000000000006"),
            PROJECT,
            "TOV_LETTER_YO",
            UUID.fromString("7e510000-0000-4000-8000-000000000007"),
            4,
            "a".repeat(64),
            "b".repeat(64),
            "AI_OPERATED",
            "c".repeat(64),
            "LABELING",
            NOW.minusSeconds(60),
            5,
            600,
            1,
            600,
            600,
            420,
            "PASS",
            0,
            null,
            "CLEAN",
            MATERIALIZED,
            UUID.fromString("7e510000-0000-4000-8000-000000000008"),
            null,
            null,
            null,
            17,
            NOW
        );
    }
}
