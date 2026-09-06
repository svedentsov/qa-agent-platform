package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushEvaluatorExecutionHistoryPort;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.identity.PushActor;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.OutcomeState;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadModels.*;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityReadPort.*;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PushEvaluatorQualitySnapshotTokenCodec;
import com.svedentsov.qa.pushquality.infrastructure.PushQualityStorageProperties;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_ORACLE_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PushEvaluatorQualityReadServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse("2026-08-30T09:00:00Z");
    private static final Capabilities CAPABILITIES = new Capabilities(
        false, true, true, true, false, false, false, false, false,
        true, false, true, true, false, List.of()
    );

    private final PushProjectScopeAuthorizer projects =
        mock(PushProjectScopeAuthorizer.class);
    private final PermissionDecisionService permissions =
        mock(PermissionDecisionService.class);
    private final PushEvaluatorExecutionHistoryPort history =
        mock(PushEvaluatorExecutionHistoryPort.class);
    private final PushEvaluatorQualityReadPort reads =
        mock(PushEvaluatorQualityReadPort.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private PushEvaluatorQualityReadService service;

    @BeforeEach
    void setUp() {
        when(projects.requireProjectAccess(any()))
            .thenReturn(Mono.just(new PushActor(null, Optional.empty(), PushActor.TrustLevel.CLIENT_ASSERTED)));
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_ORACLE_READ))
            .thenReturn(Mono.error(new AccessDeniedException(
                "PUSH_QUALITY_ORACLE_READ required"
            )));
        when(reads.comparisonOutcome(any(), any(), any())).thenReturn(
            Mono.just(new ComparisonOutcomeView(
                10, 8, 2, 1, 2, 5, 1, 1, 0.42, "USD"
            ))
        );
        VersionView a = version(
            "20000000-0000-0000-0000-000000000001", 3, 'a'
        );
        VersionView b = version(
            "20000000-0000-0000-0000-000000000002", 7, 'b'
        );
        when(reads.listCatalog()).thenReturn(Flux.just(
            new CatalogEntry("CHECK_ALPHA", "Alpha", "CONTENT", a),
            new CatalogEntry("CHECK_BETA", "Beta", "CONTENT", b)
        ));
        when(reads.listLatestMarkers(any(), any())).thenReturn(Flux.just(
            new LatestMarker(
                "CHECK_ALPHA",
                UUID.fromString("30000000-0000-0000-0000-000000000001"),
                null, null, ComparisonStatus.EVIDENCE_RUNNING, 4,
                NOW.minusSeconds(30), 0.01
            )
        ));
        UUID run1 = UUID.fromString("40000000-0000-0000-0000-000000000001");
        UUID run2 = UUID.fromString("40000000-0000-0000-0000-000000000002");
        when(history.listFleet(any())).thenReturn(Flux.just(
            run("CHECK_ALPHA", a, run1, NOW.minusSeconds(7200), 0.91),
            run("CHECK_BETA", b, run1, NOW.minusSeconds(7200), 0.87),
            run("CHECK_ALPHA", a, run2, NOW.minusSeconds(3600), 0.93),
            run("CHECK_BETA", b, run2, NOW.minusSeconds(3600), 0.89)
        ));
        PushEvaluatorQualitySnapshotTokenCodec tokenCodec =
            new PushEvaluatorQualitySnapshotTokenCodec(
                new PushQualityStorageProperties("isolated-test-integrity-secret-0123456789"), mapper
            );
        service = new PushEvaluatorQualityReadService(
            projects, permissions, history, reads, tokenCodec, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void matrixIsBulkSnapshotBoundAndNeverInventsTruthMetrics() throws Exception {
        Matrix first = service.matrix(query(PROJECT_ID, null, null), CAPABILITIES)
            .block();

        assertThat(first).isNotNull();
        assertThat(first.columns()).hasSize(2);
        assertThat(first.rows()).hasSize(1);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.nextCursor()).isNotBlank();
        assertThat(first.rows().getFirst().latestRecommendation()).isNull();
        assertThat(first.rows().getFirst().fleetRank()).isEqualTo(1);
        assertThat(first.rows().getFirst().fdrAdjustedPValue()).isEqualTo(0.01);
        assertThat(mapper.writeValueAsString(first))
            .doesNotContain("ACCURACY", "\"F1\"", "FALSE_POSITIVE");

        Matrix replay = service.matrix(query(
            PROJECT_ID, first.snapshotToken(), null
        ), CAPABILITIES).block();
        assertThat(replay).isNotNull();
        assertThat(replay.asOf()).isEqualTo(first.asOf());
        assertThat(replay.cohortHash()).isEqualTo(first.cohortHash());
        assertThat(replay.etag()).isEqualTo(first.etag());
        verify(history, org.mockito.Mockito.times(2)).listFleet(any());
    }

    @Test
    void matrixUsesTheSharedBatchAllCorrectionsRunScopeContract() {
        service.matrix(new PushEvaluatorQualityReadService.MatrixQuery(
            PROJECT_ID, 30, null, "OPERATIONAL_SCORE", null,
            false, null, 100, null
        ), CAPABILITIES).block();
        service.matrix(new PushEvaluatorQualityReadService.MatrixQuery(
            PROJECT_ID, 30, "corrections", "OPERATIONAL_SCORE", null,
            false, null, 100, null
        ), CAPABILITIES).block();

        ArgumentCaptor<PushEvaluatorExecutionHistoryPort.FleetExecutionQuery>
            queries = ArgumentCaptor.forClass(
            PushEvaluatorExecutionHistoryPort.FleetExecutionQuery.class
        );
        verify(history, org.mockito.Mockito.times(2))
            .listFleet(queries.capture());
        assertThat(queries.getAllValues()).extracting(
            PushEvaluatorExecutionHistoryPort.FleetExecutionQuery::runScope
        ).containsExactly("BATCH", "CORRECTIONS");

        assertThatThrownBy(() -> service.matrix(
            new PushEvaluatorQualityReadService.MatrixQuery(
                PROJECT_ID, 30, "COMPLETED", "OPERATIONAL_SCORE", null,
                false, null, 100, null
            ), CAPABILITIES
        ).block()).isInstanceOf(PushQualityFailure.class)
            .hasMessage("INVALID_RUN_SCOPE");
    }

    @Test
    void rejectsSnapshotAndCursorReuseOutsideTheirExactScope() {
        Matrix first = service.matrix(query(PROJECT_ID, null, null), CAPABILITIES)
            .block();
        Matrix second = service.matrix(new PushEvaluatorQualityReadService.MatrixQuery(
            PROJECT_ID, 30, "ALL", "OPERATIONAL_SCORE", "beta", false,
            null, 1, null
        ), CAPABILITIES).block();
        assertThat(first).isNotNull();
        assertThat(second).isNotNull();

        UUID anotherProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000002"
        );
        assertThatThrownBy(() -> service.matrix(query(
            anotherProject, first.snapshotToken(), null
        ), CAPABILITIES).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("EVALUATOR_QUALITY_SNAPSHOT_SCOPE_MISMATCH");

        assertThatThrownBy(() -> service.matrix(
            new PushEvaluatorQualityReadService.MatrixQuery(
                PROJECT_ID, 30, "ALL", "OPERATIONAL_SCORE", "beta", false,
                first.nextCursor(), 1, second.snapshotToken()
            ), CAPABILITIES
        ).block())
            .isInstanceOf(PushQualityFailure.class)
            .hasMessage("INVALID_EVALUATOR_QUALITY_CURSOR");
    }

    @Test
    void exploratoryComparisonNeverExposesApprovalOrBaselineMutationCapabilities() {
        UUID comparisonId = UUID.fromString(
            "30000000-0000-0000-0000-000000000009"
        );
        VersionView baseline = version(
            "20000000-0000-0000-0000-000000000001", 3, 'a'
        );
        VersionView candidate = version(
            "20000000-0000-0000-0000-000000000002", 7, 'b'
        );
        when(reads.findComparison(PROJECT_ID, "CHECK_ALPHA", comparisonId))
            .thenReturn(Mono.just(new ComparisonView(
                comparisonId, PROJECT_ID, "CHECK_ALPHA", "Alpha",
                ComparisonType.PAIR, ComparisonPurpose.EXPLORATORY,
                ComparisonStatus.READY, baseline, candidate,
                UUID.fromString("60000000-0000-0000-0000-000000000001"),
                1, "NO_REGRESSION", List.of(), null,
                "content-hash", "metric-hash", 7, null, "author",
                NOW.minusSeconds(60), NOW, NOW, null
            )));
        when(reads.listEvidence(PROJECT_ID, "CHECK_ALPHA", comparisonId))
            .thenReturn(Flux.empty());

        Comparison comparison = service.comparison(
            PROJECT_ID, "CHECK_ALPHA", comparisonId, CAPABILITIES
        ).block();

        assertThat(comparison).isNotNull();
        assertThat(comparison.summary().purpose()).isEqualTo("EXPLORATORY");
        assertThat(comparison.capabilities().canCreateComparison()).isTrue();
        assertThat(comparison.capabilities().canCancelOrRetry()).isTrue();
        assertThat(comparison.capabilities().canDecide()).isFalse();
        assertThat(comparison.capabilities().canOverride()).isFalse();
        assertThat(comparison.capabilities().canPinBaseline()).isFalse();
        assertThat(comparison.outcomes().matchedCount()).isEqualTo(8);
        assertThat(comparison.outcomes().excludedCount()).isEqualTo(2);
        assertThat(comparison.outcomes().durationMs()).isEqualTo(60_000);
        assertThat(comparison.outcomes().attributedCost()).isEqualTo(0.42);
        assertThat(comparison.outcomes().currency()).isEqualTo("USD");
    }

    @Test
    void oracleDeniedItemsUseASeparateShapeWithoutIndirectTruthLeak()
        throws Exception {
        UUID comparisonId = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );
        UUID itemId = UUID.fromString(
            "50000000-0000-0000-0000-000000000001"
        );
        UUID sourceRunId = UUID.fromString(
            "40000000-0000-0000-0000-000000000001"
        );
        UUID sourceRowId = UUID.fromString(
            "41000000-0000-0000-0000-000000000001"
        );
        UUID rowEvaluationId = UUID.fromString(
            "42000000-0000-0000-0000-000000000001"
        );
        VersionView candidate = version(
            "20000000-0000-0000-0000-000000000001", 3, 'a'
        );
        when(reads.findComparison(PROJECT_ID, "CHECK_ALPHA", comparisonId))
            .thenReturn(Mono.just(new ComparisonView(
                comparisonId, PROJECT_ID, "CHECK_ALPHA", "Alpha",
                ComparisonType.INITIAL_BASELINE, ComparisonPurpose.APPROVAL,
                ComparisonStatus.READY, null, candidate,
                UUID.fromString("60000000-0000-0000-0000-000000000001"),
                1, "INITIAL_BASELINE_READY", List.of(), null,
                "content-hash", "metric-hash", 7, null, "author",
                NOW.minusSeconds(60), NOW, NOW, null
            )));
        when(reads.listItems(
            PROJECT_ID, "CHECK_ALPHA", comparisonId, "", 0, 51
        )).thenReturn(Flux.just(new ItemView(
            itemId, EvidenceSource.GOLDEN,
            sourceRunId, sourceRowId, rowEvaluationId,
            itemId, 1,
            "NEGATIVE", null, "POSITIVE", "FALSE_POSITIVE", null,
            false, null,
            mapper.createObjectNode().put("title", "Проверяемая строка"),
            mapper.createObjectNode().put("truth", "NEGATIVE"), null,
            mapper.createObjectNode().set("CHECK_ALPHA",
                mapper.createObjectNode().put("decision", "FAIL")
                    .put("reason", "sensitive reason")),
            null, "COMPLETED", null, null, 1.0
        )));
        when(reads.countItems(
            PROJECT_ID, "CHECK_ALPHA", comparisonId, ""
        )).thenReturn(Mono.just(1L));

        EvidenceItemPage page = service.comparisonItems(
            PROJECT_ID, "CHECK_ALPHA", comparisonId, null,
            null, 50, CAPABILITIES
        ).block();

        assertThat(page).isNotNull();
        String json = mapper.writeValueAsString(page);
        assertThat(json).contains("REDACTED_OPERATIONAL_EVIDENCE")
            .contains("candidateOutput")
            .contains(sourceRunId.toString(), sourceRowId.toString(),
                rowEvaluationId.toString())
            .contains("/ai-agent-testing/push-quality/" + sourceRunId)
            .contains("evaluatorCode=CHECK_ALPHA")
            .doesNotContain(
                "transition", "classification", "expected",
                "baselineOutput", "candidateCorrect", "sampleWeight",
                "sensitive reason", "NEGATIVE"
            );
    }

    @Test
    void detailUsesServerDeclaredComparabilitySegmentsAcrossVersionBoundaries() {
        VersionView firstVersion = version(
            "20000000-0000-0000-0000-000000000001", 3, 'a'
        );
        VersionView secondVersion = version(
            "20000000-0000-0000-0000-000000000002", 7, 'b'
        );
        UUID firstRun = UUID.fromString(
            "40000000-0000-0000-0000-000000000011"
        );
        UUID secondRun = UUID.fromString(
            "40000000-0000-0000-0000-000000000012"
        );
        UUID thirdRun = UUID.fromString(
            "40000000-0000-0000-0000-000000000013"
        );
        when(reads.findCatalog("CHECK_ALPHA")).thenReturn(Mono.just(
            new CatalogEntry("CHECK_ALPHA", "Alpha", "CONTENT", secondVersion)
        ));
        when(reads.findBaselineHead(PROJECT_ID, "CHECK_ALPHA"))
            .thenReturn(Mono.empty());
        when(reads.listVersions("CHECK_ALPHA", 50))
            .thenReturn(Flux.just(firstVersion, secondVersion));
        when(reads.listPolicies(PROJECT_ID, "CHECK_ALPHA"))
            .thenReturn(Flux.empty());
        when(history.list(any())).thenReturn(Flux.just(
            run("CHECK_ALPHA", firstVersion, firstRun, NOW.minusSeconds(300), 0.91),
            run("CHECK_ALPHA", firstVersion, secondRun, NOW.minusSeconds(200), 0.92),
            run("CHECK_ALPHA", secondVersion, thirdRun, NOW.minusSeconds(100), 0.93)
        ));
        when(reads.listComparisons(PROJECT_ID, "CHECK_ALPHA", 0, 50))
            .thenReturn(Flux.empty());
        when(reads.listEvidenceForEvaluator(PROJECT_ID, "CHECK_ALPHA"))
            .thenReturn(Flux.empty());

        Detail detail = service.evaluatorDetail(
            PROJECT_ID, "CHECK_ALPHA", 30, "ALL", "F1", CAPABILITIES
        ).block();

        assertThat(detail).isNotNull();
        List<OperationalPoint> points = detail.timeline().stream()
            .map(OperationalPoint.class::cast).toList();
        assertThat(points).allSatisfy(point -> {
            assertThat(point.comparable()).isTrue();
            assertThat(point.comparabilitySegmentId())
                .startsWith("operational:").hasSize(76);
        });
        assertThat(points.get(0).comparabilitySegmentId())
            .isEqualTo(points.get(1).comparabilitySegmentId())
            .isNotEqualTo(points.get(2).comparabilitySegmentId());
    }

    @Test
    void truthDerivedItemFiltersRequireOraclePermission() {
        UUID comparisonId = UUID.fromString(
            "30000000-0000-0000-0000-000000000001"
        );

        assertThatThrownBy(() -> service.comparisonItems(
            PROJECT_ID, "CHECK_ALPHA", comparisonId, "FALSE_POSITIVE",
            null, 50, CAPABILITIES
        ).block()).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void crossProjectDenialStopsBeforeAnyReadBoundaryInvocation() {
        UUID foreignProject = UUID.fromString(
            "10000000-0000-0000-0000-000000000099"
        );
        when(projects.requireProjectAccess(foreignProject)).thenReturn(
            Mono.error(new AccessDeniedException("project access denied"))
        );
        clearInvocations(history, reads);

        assertThatThrownBy(() -> service.matrix(
            query(foreignProject, null, null), CAPABILITIES
        ).block()).isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(history, reads);
    }

    @Test
    void fleetOf125EvaluatorsAnd110RunsUsesOneBoundedBulkRead() {
        List<CatalogEntry> catalog = new ArrayList<>();
        List<ExecutionSummary> executions = new ArrayList<>();
        for (int evaluatorIndex = 0; evaluatorIndex < 125; evaluatorIndex++) {
            String code = "CHECK_" + String.format("%03d", evaluatorIndex);
            VersionView version = new VersionView(
                new UUID(20, evaluatorIndex + 1L), 1,
                Integer.toHexString(evaluatorIndex % 16).repeat(64), "v1"
            );
            catalog.add(new CatalogEntry(code, code, "CONTENT", version));
            for (int runIndex = 0; runIndex < 110; runIndex++) {
                UUID runId = new UUID(40, runIndex + 1L);
                executions.add(run(
                    code, version, runId,
                    NOW.minusSeconds((long) (110 - runIndex) * 60),
                    0.75 + (evaluatorIndex % 10) / 100.0
                ));
            }
        }
        when(reads.listCatalog()).thenReturn(Flux.fromIterable(catalog));
        when(reads.listLatestMarkers(any(), any())).thenReturn(Flux.empty());
        when(history.listFleet(any())).thenAnswer(invocation -> {
            PushEvaluatorExecutionHistoryPort.FleetExecutionQuery query =
                invocation.getArgument(0);
            assertThat(query.columnLimit()).isEqualTo(8);
            assertThat(query.resultLimit()).isEqualTo(20_000);
            return Flux.fromIterable(executions)
                // The production repository applies the same fixed-column
                // window before returning the fleet result.
                .filter(run -> run.runId().getLeastSignificantBits() > 102L);
        });
        clearInvocations(history, reads);

        Matrix matrix = service.matrix(
            new PushEvaluatorQualityReadService.MatrixQuery(
                PROJECT_ID, 30, "ALL", "OPERATIONAL_SCORE", null,
                false, null, 100, null
            ),
            CAPABILITIES
        ).block();

        assertThat(matrix).isNotNull();
        assertThat(matrix.columns()).hasSize(8);
        assertThat(matrix.rows()).hasSize(100);
        assertThat(matrix.totalRows()).isEqualTo(125);
        assertThat(matrix.hasMore()).isTrue();
        assertThat(matrix.nextCursor()).isNotBlank();
        assertThat(matrix.rows()).allSatisfy(row ->
            assertThat(row.cells()).hasSize(8)
        );
        assertThat(matrix.snapshotToken()).isNotBlank();
        assertThat(matrix.cohortHash()).isNotBlank();
        verify(history, org.mockito.Mockito.times(1)).listFleet(any());
        verify(reads, org.mockito.Mockito.times(1)).listCatalog();
        verify(reads, org.mockito.Mockito.times(1))
            .listLatestMarkers(any(), any());
    }

    private static PushEvaluatorQualityReadService.MatrixQuery query(
        UUID projectId,
        String snapshot,
        String cursor
    ) {
        return new PushEvaluatorQualityReadService.MatrixQuery(
            projectId, 30, "ALL", "OPERATIONAL_SCORE", null, false,
            cursor, 1, snapshot
        );
    }

    private static VersionView version(String id, int version, char digest) {
        return new VersionView(
            UUID.fromString(id), version, String.valueOf(digest).repeat(64),
            "v" + version
        );
    }

    private static ExecutionSummary run(
        String evaluator,
        VersionView version,
        UUID runId,
        Instant startedAt,
        double score
    ) {
        return new ExecutionSummary(
            PROJECT_ID, evaluator, version.versionId(), version.version(),
            runId,
            UUID.nameUUIDFromBytes(("profile-" + runId).getBytes()), null,
            "Default", 1, "CONTENT", List.of("LLM"),
            "COMPLETED", "READY", OutcomeState.SCORED, "PASS",
            100, 100, (int) Math.round((1 - score) * 100), 100,
            1000, 500, 1500, null, false, startedAt,
            startedAt.plusSeconds(120), "/runs/" + runId,
            "push-evaluator-result-envelope-v2",
            BigDecimal.valueOf(score).setScale(
                2,
                java.math.RoundingMode.HALF_UP
            ),
            BigDecimal.ONE
        );
    }
}
