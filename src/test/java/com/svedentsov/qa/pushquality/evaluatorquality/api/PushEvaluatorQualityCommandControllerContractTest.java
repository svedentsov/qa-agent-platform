package com.svedentsov.qa.pushquality.evaluatorquality.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PolicyResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CostEstimateStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.RateCardResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PreflightRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ResolvedPreflight;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.StoredComparison;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionPort.DecisionCommitted;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityDecisionService;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityLifecycleService;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceRevisionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.OracleAuthorityModel;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityCommandControllerContractTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID COMPARISON_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000002"
    );
    private static final String EVALUATOR = "factual-accuracy";
    private static final String HASH = "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");

    @Test
    void preflightIsSideEffectFreeAndExplicitCreateReturns202Location() {
        PushEvaluatorQualityComparisonService comparisons = mock(
            PushEvaluatorQualityComparisonService.class
        );
        PushEvaluatorQualityLifecycleService lifecycle = mock(
            PushEvaluatorQualityLifecycleService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT_ID))
            .thenReturn(Mono.empty());
        ResolvedPreflight preflight = preflight();
        when(comparisons.preflight(eq(PROJECT_ID), eq(EVALUATOR), any()))
            .thenReturn(Mono.just(preflight));
        when(comparisons.create(
            eq(PROJECT_ID), eq(EVALUATOR), eq(preflight.preflightId()),
            eq("idempotency-key-0001"), any()
        )).thenReturn(Mono.just(comparison()));
        PushEvaluatorQualityComparisonController controller =
            new PushEvaluatorQualityComparisonController(
                comparisons, lifecycle, capabilities
            );

        var preview = controller.preflight(
            PROJECT_ID, EVALUATOR, preflight.request()
        ).block();

        assertThat(preview).isNotNull();
        assertThat(preview.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(preview.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(preview.getBody()).isNotNull();
        assertThat(preview.getBody().preflightId())
            .isEqualTo(preflight.preflightId());
        assertThat(preview.getBody().evidence())
            .filteredOn(value -> "PRODUCTION".equals(value.source()))
            .singleElement()
            .satisfies(value -> {
                assertThat(value.effectiveSampleSize()).isEqualTo(3.0);
                assertThat(value.oracleAuthorityModel())
                    .isEqualTo("HUMAN_INDEPENDENT");
            });
        verify(comparisons, never()).create(
            any(), anyString(), any(), anyString(), any()
        );
        verify(lifecycle, never()).retry(
            any(), anyString(), any(), anyString(), any()
        );

        var accepted = controller.create(
            PROJECT_ID, EVALUATOR, "idempotency-key-0001", UUID.randomUUID(),
            new PushEvaluatorQualityComparisonController
                .CreateComparisonRequestV1(preflight.preflightId())
        ).block();

        String location = "/api/v1/projects/" + PROJECT_ID
            + "/push-evaluators/" + EVALUATOR
            + "/quality-comparisons/" + COMPARISON_ID;
        assertThat(accepted).isNotNull();
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(accepted.getHeaders().getLocation()).hasToString(location);
        assertThat(accepted.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(accepted.getBody()).isNotNull();
        assertThat(accepted.getBody().comparisonId()).isEqualTo(COMPARISON_ID);
        assertThat(accepted.getBody().location()).isEqualTo(location);
    }

    @Test
    void decisionReceiptCarriesCommittedEventRevisionAndReadModelVersion() {
        PushEvaluatorQualityDecisionService decisions = mock(
            PushEvaluatorQualityDecisionService.class
        );
        PushEvaluatorQualityCapabilitiesService capabilities = mock(
            PushEvaluatorQualityCapabilitiesService.class
        );
        when(capabilities.requireCommandsEnabled(PROJECT_ID))
            .thenReturn(Mono.empty());
        UUID eventId = UUID.fromString(
            "30000000-0000-0000-0000-000000000003"
        );
        when(decisions.decide(
            eq(PROJECT_ID), eq(EVALUATOR), eq(COMPARISON_ID),
            eq(HumanVerdict.APPROVED), eq("reviewed evidence"),
            eq(false), eq("snapshot-v1"), eq(HASH), eq(HASH),
            eq("idempotency-key-0002"), any()
        )).thenReturn(Mono.just(new DecisionCommitted(
            eventId, COMPARISON_ID, HumanVerdict.APPROVED,
            DecisionSubtype.STANDARD, "qa-lead", "reviewed evidence",
            RecommendationStatus.NO_MATERIAL_CHANGE, HASH,
            12L, 5L, 7L, NOW
        )));
        PushEvaluatorQualityDecisionController controller =
            new PushEvaluatorQualityDecisionController(decisions, capabilities);

        var response = controller.decide(
            PROJECT_ID, EVALUATOR, COMPARISON_ID,
            "idempotency-key-0002", HASH, UUID.randomUUID(),
            new PushEvaluatorQualityDecisionController.DecisionRequestV1(
                "APPROVE", "reviewed evidence", "snapshot-v1", HASH
            )
        ).block();

        assertThat(response).isNotNull();
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().eventId()).isEqualTo(eventId);
        assertThat(response.getBody().aggregateRevision()).isEqualTo(12L);
        assertThat(response.getBody().expectedReadModelVersion()).isEqualTo(12L);
        assertThat(response.getBody().committedAt()).isEqualTo(NOW);
    }

    private static ResolvedPreflight preflight() {
        UUID preflightId = UUID.fromString(
            "40000000-0000-0000-0000-000000000004"
        );
        UUID candidateId = UUID.fromString(
            "50000000-0000-0000-0000-000000000005"
        );
        UUID policyId = UUID.fromString(
            "60000000-0000-0000-0000-000000000006"
        );
        UUID goldenRevision = UUID.fromString(
            "70000000-0000-0000-0000-000000000007"
        );
        UUID productionRevision = UUID.fromString(
            "80000000-0000-0000-0000-000000000008"
        );
        PreflightRequest request = new PreflightRequest(
            ComparisonType.INITIAL_BASELINE, ComparisonPurpose.APPROVAL,
            BaselineMode.NONE, null, candidateId, policyId,
            goldenRevision, productionRevision
        );
        EvaluatorVersionRef candidate = new EvaluatorVersionRef(
            candidateId, 3, HASH, "author"
        );
        List<ResolvedEvidence> evidence = List.of(
            evidence(EvidenceSource.GOLDEN, goldenRevision),
            evidence(EvidenceSource.PRODUCTION, productionRevision)
        );
        return new ResolvedPreflight(
            preflightId, PROJECT_ID, EVALUATOR, "qa-lead", UUID.randomUUID(),
            request, 0L, null, candidate,
            new PolicyResolution(
                policyId, 2L, HASH, true, TaskType.BINARY,
                new ObjectMapper().createObjectNode()
            ),
            evidence, true, 2, 8_000, 0.75,
            new RateCardResolution(
                UUID.randomUUID(), "OLLAMA", "gpt-oss:20b", "USD",
                BigDecimal.ONE, BigDecimal.ONE, true
            ),
            CostEstimateStatus.ESTIMATED,
            CostAttributionStatus.UNAVAILABLE, List.of(), HASH, HASH,
            NOW, NOW.plusSeconds(900)
        );
    }

    private static ResolvedEvidence evidence(
        EvidenceSource source,
        UUID revisionId
    ) {
        return new ResolvedEvidence(
            new EvidenceRevisionRef(
                source, OracleAuthorityModel.HUMAN_INDEPENDENT,
                UUID.randomUUID(), revisionId, HASH, HASH,
                source == EvidenceSource.PRODUCTION ? HASH : null
            ),
            "READY", 400, 400, 0,
            source == EvidenceSource.PRODUCTION ? 3.0 : null
        );
    }

    private static StoredComparison comparison() {
        UUID candidateId = UUID.fromString(
            "50000000-0000-0000-0000-000000000005"
        );
        return new StoredComparison(
            COMPARISON_ID, PROJECT_ID, EVALUATOR,
            ComparisonType.INITIAL_BASELINE, ComparisonPurpose.APPROVAL,
            ComparisonStatus.REQUESTED, null,
            new EvaluatorVersionRef(candidateId, 3, HASH, "author"),
            UUID.fromString("60000000-0000-0000-0000-000000000006"),
            HASH, null, null, null, null, 0L, 1L, null,
            "qa-lead", NOW, NOW, null
        );
    }
}
