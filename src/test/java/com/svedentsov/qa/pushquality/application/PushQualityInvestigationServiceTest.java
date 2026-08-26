package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedResultFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedRowFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.AffectedRowsFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.EvaluatorFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.InvestigationFacts;
import com.svedentsov.qa.pushquality.application.PushQualityInvestigationQueryPort.RunFacts;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.AffectedRowsSort;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.BaselineMode;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Hierarchy;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.InvestigationRequest;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.Metric;
import com.svedentsov.qa.pushquality.domain.PushQualityInvestigationContracts.RunScope;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushQualityInvestigationServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "81000000-0000-0000-0000-000000000001"
    );
    private static final UUID BASELINE_RUN = UUID.fromString(
        "82000000-0000-0000-0000-000000000001"
    );
    private static final UUID CANDIDATE_RUN = UUID.fromString(
        "82000000-0000-0000-0000-000000000002"
    );
    private static final UUID PROFILE_ID = UUID.fromString(
        "83000000-0000-0000-0000-000000000001"
    );
    private static final UUID EVALUATOR_VERSION_ID = UUID.fromString(
        "84000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROW_ID = UUID.fromString(
        "85000000-0000-0000-0000-000000000001"
    );
    private static final UUID ROW_EVALUATION_ID = UUID.fromString(
        "86000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse(
        "2026-08-29T12:00:00Z"
    );
    private static final String CONFIG = "a".repeat(64);
    private static final String POPULATION = "b".repeat(64);

    private PushQualityInvestigationQueryPort queries;
    private PushQualityInvestigationService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer authorizer = mock(
            PushProjectScopeAuthorizer.class
        );
        queries = mock(PushQualityInvestigationQueryPort.class);
        service = new PushQualityInvestigationService(
            authorizer,
            queries,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(authorizer.requireProjectAccess(PROJECT_ID))
            .thenReturn(Mono.just(mock(RequestIdentity.class)));
    }

    @Test
    void buildsComparableSnapshotAndBindsAffectedRowsToSelection() {
        when(queries.investigate(
            eq(PROJECT_ID),
            eq(NOW.minusSeconds(90L * 24 * 60 * 60)),
            eq(NOW),
            eq(java.util.Set.of("INITIAL", "FULL_RESCORE")),
            eq(16)
        )).thenReturn(Mono.just(new InvestigationFacts(
            NOW.minusSeconds(60),
            List.of(
                run(
                    BASELINE_RUN,
                    NOW.minusSeconds(86_400),
                    CONFIG,
                    new BigDecimal("99.30"),
                    evaluator(new BigDecimal("98.00"), 10, 0)
                ),
                run(
                    CANDIDATE_RUN,
                    NOW.minusSeconds(3_600),
                    CONFIG,
                    new BigDecimal("99.00"),
                    evaluator(new BigDecimal("97.70"), 9, 3)
                )
            )
        )));

        InvestigationRequest request = new InvestigationRequest(
            90,
            RunScope.BATCH,
            null,
            BaselineMode.PREVIOUS_COMPATIBLE,
            null,
            Hierarchy.MACRO,
            Metric.DELTA
        );

        var response = service.investigate(PROJECT_ID, request).block();

        assertThat(response).isNotNull();
        assertThat(response.contractVersion())
            .isEqualTo("push-quality-investigation-v1");
        assertThat(response.snapshot().token()).matches("[0-9a-f]{64}");
        assertThat(response.selection().candidateRunId())
            .isEqualTo(CANDIDATE_RUN);
        assertThat(response.selection().baselineRunId())
            .isEqualTo(BASELINE_RUN);
        assertThat(response.selection().populationCompatibilityStatus())
            .isEqualTo("COMPATIBLE");
        assertThat(response.anomalies())
            .extracting(value -> value.type())
            .contains("REGRESSION", "COVERAGE_LOSS", "EXECUTION_INCOMPLETE");

        var evaluatorRow = response.hierarchyRows().stream()
            .filter(row -> "EVALUATOR".equals(row.nodeType()))
            .filter(row -> "RU_TONE_PUSH".equals(row.code()))
            .findFirst()
            .orElseThrow();
        var candidateCell = evaluatorRow.cells().stream()
            .filter(cell -> CANDIDATE_RUN.equals(cell.runId()))
            .findFirst()
            .orElseThrow();
        assertThat(candidateCell.metricComparabilityStatus())
            .isEqualTo("COMPARABLE");
        assertThat(candidateCell.delta()).isEqualByComparingTo("-0.300");
        assertThat(candidateCell.affectedRowCount()).isEqualTo(3);
        assertThat(candidateCell.anomalyIds()).isNotEmpty();

        when(queries.findAffectedRows(
            PROJECT_ID,
            CANDIDATE_RUN,
            List.of("RU_TONE_PUSH"),
            PushQualityInvestigationService.ATTENTION_SCORE_EXCLUSIVE,
            AffectedRowsSort.ATTENTION_FIRST,
            0,
            25
        )).thenReturn(Mono.just(new AffectedRowsFacts(
            1,
            List.of(new AffectedRowFacts(
                ROW_ID,
                12,
                ROW_EVALUATION_ID,
                "REVIEW",
                "REVIEW",
                "AVAILABLE",
                "AVAILABLE",
                List.of(new AffectedResultFacts(
                    "RU_TONE_PUSH",
                    "COMPLETED",
                    new BigDecimal("70.00"),
                    "Несовпадение тона",
                    true
                ))
            ))
        )));

        var affected = service.affectedRows(
            PROJECT_ID,
            response.snapshot().token(),
            candidateCell.selectionId(),
            0,
            25,
            AffectedRowsSort.ATTENTION_FIRST
        ).block();

        assertThat(affected).isNotNull();
        assertThat(affected.selection().runId()).isEqualTo(CANDIDATE_RUN);
        assertThat(affected.items()).hasSize(1);
        assertThat(affected.items().getFirst().sourcePreviewAllowed()).isFalse();
        var exact = affected.items().getFirst().results().getFirst();
        assertThat(exact.rowEvaluationId()).isEqualTo(ROW_EVALUATION_ID);
        assertThat(exact.hasEvidence()).isTrue();
        assertThat(exact.rowDetailUrl()).contains(
            CANDIDATE_RUN.toString(),
            ROW_ID.toString(),
            ROW_EVALUATION_ID.toString()
        );
        verify(queries).findAffectedRows(
            PROJECT_ID,
            CANDIDATE_RUN,
            List.of("RU_TONE_PUSH"),
            PushQualityInvestigationService.ATTENTION_SCORE_EXCLUSIVE,
            AffectedRowsSort.ATTENTION_FIRST,
            0,
            25
        );
    }

    @Test
    void rejectsExplicitBaselineWithDifferentPopulationContract() {
        when(queries.investigate(
            eq(PROJECT_ID),
            any(),
            eq(NOW),
            any(),
            eq(16)
        )).thenReturn(Mono.just(new InvestigationFacts(
            NOW,
            List.of(
                run(
                    BASELINE_RUN,
                    NOW.minusSeconds(7_200),
                    CONFIG,
                    new BigDecimal("99.30"),
                    evaluator(new BigDecimal("98.00"), 10, 0)
                ),
                run(
                    CANDIDATE_RUN,
                    NOW.minusSeconds(3_600),
                    "c".repeat(64),
                    new BigDecimal("99.00"),
                    evaluator(new BigDecimal("97.70"), 10, 1)
                )
            )
        )));

        StepVerifier.create(service.investigate(
                PROJECT_ID,
                new InvestigationRequest(
                    30,
                    RunScope.ALL,
                    CANDIDATE_RUN,
                    BaselineMode.EXPLICIT,
                    BASELINE_RUN,
                    Hierarchy.FORMULA,
                    Metric.SCORE
                )
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(PushQualityFailure.FailureKind.CONFLICT);
                assertThat(error.getMessage()).contains(
                    "CONFIG_FINGERPRINT_DIFFERS"
                );
            })
            .verify();
    }

    private static RunFacts run(
        UUID runId,
        Instant completedAt,
        String config,
        BigDecimal score,
        EvaluatorFacts evaluator
    ) {
        return new RunFacts(
            runId,
            runId + ".csv",
            "AVAILABLE",
            "INITIAL",
            "COMPLETED",
            10,
            10,
            score,
            "PASS",
            runId.equals(CANDIDATE_RUN) ? "REVIEW" : "PASS",
            config,
            POPULATION,
            PROFILE_ID,
            4,
            completedAt.minusSeconds(120),
            completedAt,
            completedAt,
            completedAt,
            List.of(evaluator)
        );
    }

    private static EvaluatorFacts evaluator(
        BigDecimal average,
        int scoredRows,
        int affectedRows
    ) {
        int observedRows = scoredRows;
        int missingRows = 10 - observedRows;
        return new EvaluatorFacts(
            1,
            "RU_TONE_PUSH",
            "Тон сообщения",
            "Проверяет тон",
            "TONE",
            "LANGUAGE_STYLE",
            EVALUATOR_VERSION_ID,
            3,
            10,
            observedRows,
            scoredRows,
            0,
            0,
            missingRows,
            affectedRows,
            BigDecimal.valueOf(scoredRows * 10L),
            average,
            scoredRows == 10 ? "COMPLETED" : "PARTIAL"
        );
    }
}
