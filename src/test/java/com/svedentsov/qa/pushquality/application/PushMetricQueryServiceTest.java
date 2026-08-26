package com.svedentsov.qa.pushquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure
        .FailureKind;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.AggregateFacts;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.PushEvaluationFilter;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotDraft;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotIdentity;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSource;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotTokenRecord;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.StoredSnapshot;
import com.svedentsov.qa.pushquality.infrastructure.PushDashboardTokenCodec;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityOperationalMetrics;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PushMetricQueryServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
            "56000000-0000-0000-0000-000000000001"
    );
    private static final UUID RUN_ID = UUID.fromString(
            "56000000-0000-0000-0000-000000000002"
    );
    private static final Instant NOW =
            Instant.parse("2026-07-28T10:00:00Z");

    @Test
    void createsStrictSnapshotAndEnforcesMismatchExpiryAndStaleness() {
        PushProjectScopeAuthorizer authorizer =
                mock(PushProjectScopeAuthorizer.class);
        PushRunRepositoryPort runs = mock(PushRunRepositoryPort.class);
        PushMetricQueryPort repository = mock(PushMetricQueryPort.class);
        PushMetricDefinitionRegistry registry =
                new PushMetricDefinitionRegistry();
        PushMetricSnapshotAssembler assembler =
                new PushMetricSnapshotAssembler(registry);
        PushDashboardTokenCodec tokens = tokenCodec();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        PushMetricQueryService service = new PushMetricQueryService(
                authorizer,
                runs,
                repository,
                registry,
                assembler,
                tokens,
                clock,
                PushQualityOperationalMetrics.noop()
        );
        SnapshotSource source = source(1, NOW.minusSeconds(1));
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(repository.loadSource(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(source));
        when(repository.findByIdentity(any())).thenReturn(Mono.empty());
        when(repository.aggregate(any(), any())).thenReturn(Mono.just(
                new AggregateFacts(
                        1,
                        0,
                        "REVIEW",
                        "REVIEW",
                        new ObjectMapper().createObjectNode()
                )
        ));
        when(repository.databaseTime()).thenReturn(Mono.just(NOW));
        AtomicReference<StoredSnapshot> persisted = new AtomicReference<>();
        when(repository.createOrLoad(any())).thenAnswer(invocation -> {
            SnapshotDraft draft = invocation.getArgument(0);
            StoredSnapshot stored = new StoredSnapshot(
                    draft.id(),
                    draft.tokenHash(),
                    draft.identity(),
                    draft.etag(),
                    draft.payload(),
                    draft.createdAt(),
                    draft.expiresAt(),
                    NOW
            );
            persisted.set(stored);
            return Mono.just(stored);
        });

        var dashboard = service.dashboard(
                RUN_ID,
                PushEvaluationFilter.unfiltered()
        ).block();

        assertThat(dashboard).isNotNull();
        assertThat(dashboard.snapshot().metrics()).hasSize(29);
        assertThat(dashboard.snapshot().registeredMetricCount())
                .isEqualTo(29);
        assertThat(dashboard.snapshot().expiresAt())
                .isEqualTo(NOW.plusSeconds(900));
        assertThat(dashboard.etag())
                .isEqualTo(persisted.get().identity().etag());
        assertThat(tokens.hash(dashboard.snapshotToken()))
                .isEqualTo(persisted.get().tokenHash());

        StoredSnapshot stored = persisted.get();
        SnapshotTokenRecord tokenRecord = new SnapshotTokenRecord(
                stored.tokenHash(),
                stored.identity(),
                PushEvaluationFilter.unfiltered(),
                stored.payload().filteredPopulation(),
                stored.createdAt(),
                stored.expiresAt(),
                NOW
        );
        when(repository.findToken(stored.tokenHash()))
                .thenReturn(Mono.just(tokenRecord));
        SnapshotSource newer = source(2, NOW.plusSeconds(1));
        when(repository.loadSource(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(newer));

        var anchored = service.dashboard(
                RUN_ID,
                dashboard.snapshotToken(),
                filterByVerdict()
        ).block();

        assertThat(anchored).isNotNull();
        assertThat(anchored.snapshot().runDecisionVersion()).isEqualTo(1);
        assertThat(anchored.snapshot().filtersFingerprint())
                .isEqualTo(filterByVerdict().fingerprint());
        assertThat(anchored.snapshot().current()).isFalse();
        assertThat(anchored.snapshotToken())
                .isNotEqualTo(dashboard.snapshotToken());

        var refreshed = service.dashboard(
                RUN_ID,
                filterByVerdict()
        ).block();

        assertThat(refreshed).isNotNull();
        assertThat(refreshed.snapshot().runDecisionVersion()).isEqualTo(2);
        assertThat(refreshed.snapshot().current()).isTrue();

        var stale = service.selection(
                RUN_ID,
                dashboard.snapshotToken(),
                PushEvaluationFilter.unfiltered()
        ).block();

        assertThat(stale).isNotNull();
        assertThat(stale.current()).isFalse();
        assertThat(stale.decisionVersion()).isEqualTo(1);
        assertThat(stale.filteredPopulation()).isZero();
        assertThatThrownBy(() -> service.selection(
                RUN_ID,
                dashboard.snapshotToken(),
                filterByVerdict()
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(FailureKind.CONFLICT));

        SnapshotTokenRecord expired = new SnapshotTokenRecord(
                stored.tokenHash(),
                stored.identity(),
                PushEvaluationFilter.unfiltered(),
                stored.payload().filteredPopulation(),
                stored.createdAt(),
                stored.expiresAt(),
                stored.expiresAt()
        );
        when(repository.findToken(stored.tokenHash()))
                .thenReturn(Mono.just(expired));
        assertThatThrownBy(() -> service.selection(
                RUN_ID,
                dashboard.snapshotToken(),
                PushEvaluationFilter.unfiltered()
        ).block())
                .isInstanceOf(PushQualityFailure.class)
                .satisfies(error -> assertThat(
                        ((PushQualityFailure) error).kind()
                ).isEqualTo(FailureKind.GONE));
    }

    @Test
    void resolvesSnapshotTokenForPausedDetailedExport() {
        PushProjectScopeAuthorizer authorizer =
                mock(PushProjectScopeAuthorizer.class);
        PushRunRepositoryPort runs = mock(PushRunRepositoryPort.class);
        PushMetricQueryPort repository = mock(PushMetricQueryPort.class);
        PushMetricDefinitionRegistry registry =
                new PushMetricDefinitionRegistry();
        PushDashboardTokenCodec tokens = tokenCodec();
        PushMetricQueryService service = new PushMetricQueryService(
                authorizer,
                runs,
                repository,
                registry,
                new PushMetricSnapshotAssembler(registry),
                tokens,
                Clock.fixed(NOW, ZoneOffset.UTC),
                PushQualityOperationalMetrics.noop()
        );
        PushEvaluationFilter filter = PushEvaluationFilter.unfiltered();
        SnapshotSource paused = new SnapshotSource(
                PROJECT_ID,
                RUN_ID,
                RunStatus.EVALUATING,
                RunType.INITIAL,
                1,
                NOW.minusSeconds(10),
                NOW.minusSeconds(2),
                NOW.minusSeconds(1),
                "e".repeat(64),
                null,
                5
        );
        SnapshotIdentity identity = new SnapshotIdentity(
                PROJECT_ID,
                RUN_ID,
                paused.decisionVersion(),
                paused.reviewCutoff(),
                paused.dataWatermark(),
                paused.configFingerprint(),
                filter.fingerprint(),
                "push-metrics-v1",
                "push-metrics-definition-v1"
        );
        String rawToken = tokens.token(identity, NOW.plusSeconds(900));
        SnapshotTokenRecord token = new SnapshotTokenRecord(
                tokens.hash(rawToken),
                identity,
                filter,
                5,
                NOW,
                NOW.plusSeconds(900),
                NOW
        );
        when(runs.findById(RUN_ID)).thenReturn(Mono.just(run()));
        when(authorizer.requireProjectAccess(PROJECT_ID))
                .thenReturn(Mono.just(identity()));
        when(repository.findToken(tokens.hash(rawToken)))
                .thenReturn(Mono.just(token));
        when(repository.loadSource(PROJECT_ID, RUN_ID))
                .thenReturn(Mono.just(paused));

        var selection = service.reportableSelection(
                RUN_ID,
                rawToken,
                filter
        ).block();

        assertThat(selection).isNotNull();
        assertThat(selection.current()).isTrue();
        assertThat(selection.filteredPopulation()).isEqualTo(5);
        assertThat(selection.decisionVersion()).isEqualTo(1);
    }

    private static SnapshotSource source(
            long decisionVersion,
            Instant reviewCutoff
    ) {
        return new SnapshotSource(
                PROJECT_ID,
                RUN_ID,
                RunStatus.COMPLETED,
                RunType.INITIAL,
                decisionVersion,
                NOW.minusSeconds(10),
                reviewCutoff,
                NOW.minusSeconds(1),
                "e".repeat(64),
                "REVIEW",
                1
        );
    }

    private static PushEvaluationFilter filterByVerdict() {
        return new PushEvaluationFilter(
                List.of(),
                List.of("REVIEW"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of()
        );
    }

    private static Run run() {
        Preflight preflight = new Preflight(
                PreflightStatus.READY,
                "UTF-8",
                ",",
                List.of("user_id", "title", "description"),
                1,
                20,
                List.of(),
                InputSchemaSnapshot.v2(),
                List.of()
        );
        return new Run(
                RUN_ID,
                PROJECT_ID,
                "owner",
                "pushquality://source",
                "a".repeat(64),
                preflight,
                UUID.randomUUID(),
                1,
                RunStatus.COMPLETED,
                1,
                1,
                1,
                75.0,
                "REVIEW",
                1,
                NOW.minusSeconds(30),
                NOW.minusSeconds(29),
                NOW.minusSeconds(20),
                NOW.minusSeconds(1),
                NOW.minusSeconds(10),
                null,
                RunType.INITIAL,
                1,
                "e".repeat(64),
                null
        );
    }

    private static RequestIdentity identity() {
        return new RequestIdentity(
                "owner",
                "owner",
                List.of("USER"),
                List.of(),
                List.of(PROJECT_ID.toString()),
                List.of(),
                RequestIdentity.TrustLevel.AUTHENTICATED
        );
    }

    private static PushDashboardTokenCodec tokenCodec() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 23);
        return new PushDashboardTokenCodec(
                new PushQualityStorageProperties(
                        "build/push-metric-query-test",
                        Base64.getEncoder().encodeToString(key)
                )
        );
    }
}
