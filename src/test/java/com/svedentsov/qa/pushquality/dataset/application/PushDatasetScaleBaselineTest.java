package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.Dataset;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetItem;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P0-09 characterizes the current full-list boundary only. It creates no
 * filesystem fixture and is deliberately not a production latency SLO: P2
 * replaces this unbounded shape with a database-backed paged query.
 */
@Tag("push-quality-performance")
class PushDatasetScaleBaselineTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "06090000-0000-4000-8000-000000000001"
    );
    private static final UUID DATASET_ID = UUID.fromString(
        "06090000-0000-4000-8000-000000000002"
    );
    private static final Instant NOW = Instant.parse("2026-09-22T00:00:00Z");
    private static final Dataset DATASET = new Dataset(
        DATASET_ID,
        PROJECT_ID,
        "",
        "",
        DatasetPurpose.REGRESSION,
        DatasetStatus.ACTIVE,
        1,
        0,
        0,
        NOW,
        NOW
    );
    private static final DatasetItem ITEM = new DatasetItem(
        UUID.fromString("06090000-0000-4000-8000-000000000003"),
        PROJECT_ID,
        DATASET_ID,
        "",
        null,
        null,
        false,
        null,
        null,
        1,
        NOW,
        NOW
    );
    private static final TransactionalOperator PASSTHROUGH =
        new TransactionalOperator() {
            @Override
            public <T> Flux<T> execute(
                org.springframework.transaction.reactive.TransactionCallback<T> action
            ) {
                return Flux.from(action.doInTransaction(null));
            }
        };

    @ParameterizedTest(name = "current full list emits every item at {0}")
    @ValueSource(ints = {10_000, 100_000, 1_000_000})
    void currentItemListHasNoScaleDependentCap(int itemCount) {
        PushProjectScopeAuthorizer projects = mock(
            PushProjectScopeAuthorizer.class
        );
        PermissionDecisionService permissions = mock(
            PermissionDecisionService.class
        );
        PushDatasetPort datasets = mock(PushDatasetPort.class);
        PushDatasetAuditPort audit = mock(PushDatasetAuditPort.class);
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(
            new PushActor("baseline", Optional.of("baseline"), PushActor.TrustLevel.AUTHENTICATED)
        ));
        when(permissions.require(any())).thenReturn(Mono.empty());
        when(datasets.findDataset(PROJECT_ID, DATASET_ID)).thenReturn(
            Mono.just(DATASET)
        );
        when(datasets.listItems(PROJECT_ID, DATASET_ID)).thenReturn(
            Flux.range(0, itemCount).map(ignored -> ITEM)
        );

        PushDatasetService service = new PushDatasetService(
            projects,
            permissions,
            datasets,
            audit,
            new PushDatasetQualityCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC),
            new ObjectMapper().findAndRegisterModules(),
            PASSTHROUGH
        );

        long started = System.nanoTime();
        Long emitted = service.listItems(PROJECT_ID, DATASET_ID)
            .count()
            .block(Duration.ofMinutes(1));
        long elapsedMillis = Duration.ofNanos(System.nanoTime() - started)
            .toMillis();

        assertThat(emitted).isEqualTo((long) itemCount);
        System.out.printf(
            "P0-09 current-list baseline: items=%d elapsedMs=%d%n",
            itemCount,
            elapsedMillis
        );
    }
}
