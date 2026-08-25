package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.EvidenceResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.CostEstimateStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunIdentity;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.ManualRunKind;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PolicyResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.PreflightRequest;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityComparisonPort.RateCardResolution;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityComparisonServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "82000000-0000-0000-0000-000000000001"
    );
    private static final UUID POLICY = UUID.fromString(
        "82000000-0000-0000-0000-000000000002"
    );
    private static final UUID CANDIDATE_ID = UUID.fromString(
        "82000000-0000-0000-0000-000000000003"
    );
    private static final UUID BASELINE_ID = UUID.fromString(
        "82000000-0000-0000-0000-000000000004"
    );
    private static final UUID GOLDEN_REVISION = UUID.fromString(
        "82000000-0000-0000-0000-000000000005"
    );
    private static final UUID PRODUCTION_REVISION = UUID.fromString(
        "82000000-0000-0000-0000-000000000006"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "82000000-0000-0000-0000-000000000007"
    );
    private static final UUID OPERATIONAL_RUN = UUID.fromString(
        "82000000-0000-0000-0000-000000000008"
    );
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");
    private static final String EVALUATOR = "TOV_TITLE_LENGTH";
    private static final String HASH = "a".repeat(64);

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private PushEvaluatorQualityComparisonPort port;
    private PushEvaluatorQualityComparisonService service;
    private EvaluatorVersionRef baseline;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        port = mock(PushEvaluatorQualityComparisonPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "qa-lead-id", List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());

        baseline = new EvaluatorVersionRef(BASELINE_ID, 1, "b".repeat(64), "author-1");
        EvaluatorVersionRef candidate = new EvaluatorVersionRef(
            CANDIDATE_ID, 2, "c".repeat(64), "author-2"
        );
        when(port.findVersion(EVALUATOR, CANDIDATE_ID))
            .thenReturn(Mono.just(candidate));
        when(port.findPolicy(PROJECT, EVALUATOR, POLICY))
            .thenReturn(Mono.just(policy()));
        when(port.findEvidence(PROJECT, GOLDEN_REVISION))
            .thenReturn(Mono.just(golden("CLEAN")));
        when(port.findEvidence(PROJECT, PRODUCTION_REVISION))
            .thenReturn(Mono.just(production(4.0)));
        when(port.findBaseline(
            PROJECT, EVALUATOR, BaselineMode.PREVIOUS_APPROVED, null
        )).thenReturn(Mono.just(baseline));
        when(port.baselineHeadRevision(PROJECT, EVALUATOR))
            .thenReturn(Mono.just(9L));
        when(port.findProfilePublication(PROJECT))
            .thenReturn(Mono.just(PUBLICATION));
        when(port.savePreflight(any())).thenAnswer(invocation ->
            Mono.just(invocation.getArgument(0))
        );
        service = new PushEvaluatorQualityComparisonService(
            projects, permissions, port, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void costRequiredPreflightPinsAuthoritativeRateCardAndEstimate() {
        RateCardResolution card = new RateCardResolution(
            UUID.randomUUID(), "OLLAMA", "gpt-oss:20b", "USD",
            new BigDecimal("4.00"), new BigDecimal("20.00"), true
        );
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.just(card));

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, pairRequest()))
            .assertNext(preflight -> {
                assertThat(preflight.eligible()).isTrue();
                assertThat(preflight.rateCard()).isEqualTo(card);
                assertThat(preflight.estimatedTokens()).isEqualTo(25_600L);
                assertThat(preflight.estimatedCost()).isEqualTo(0.512d);
                assertThat(preflight.estimateStatus())
                    .isEqualTo(CostEstimateStatus.ESTIMATED);
                assertThat(preflight.costStatus())
                    .isEqualTo(CostAttributionStatus.UNAVAILABLE);
                assertThat(preflight.reasonCodes())
                    .doesNotContain("RATE_CARD_NOT_CONFIGURED");
            })
            .verifyComplete();
    }

    @Test
    void costRequiredPreflightFailsClosedWithoutExactRateCard() {
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.empty());

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, pairRequest()))
            .assertNext(preflight -> {
                assertThat(preflight.eligible()).isFalse();
                assertThat(preflight.rateCard()).isNull();
                assertThat(preflight.estimatedCost()).isNull();
                assertThat(preflight.estimateStatus())
                    .isEqualTo(CostEstimateStatus.NOT_CONFIGURED);
                assertThat(preflight.costStatus())
                    .isEqualTo(CostAttributionStatus.UNAVAILABLE);
                assertThat(preflight.reasonCodes())
                    .contains("RATE_CARD_NOT_CONFIGURED");
            })
            .verifyComplete();
    }

    @Test
    void manualOperationalSelectorBecomesTypedAndResolvesOneDatasetRun() {
        ManualRunIdentity identity = new ManualRunIdentity(
            ManualRunKind.OPERATIONAL_RUN, OPERATIONAL_RUN
        );
        when(port.findBaseline(
            PROJECT, EVALUATOR, BaselineMode.MANUAL_RUN, identity
        )).thenReturn(Mono.just(baseline));
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.just(deterministicCard()));
        PreflightRequest request = new PreflightRequest(
            ComparisonType.PAIR, ComparisonPurpose.EXPLORATORY,
            BaselineMode.MANUAL_RUN, OPERATIONAL_RUN.toString(),
            CANDIDATE_ID, POLICY, GOLDEN_REVISION, PRODUCTION_REVISION
        );

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, request))
            .assertNext(preflight -> assertThat(preflight.request().baselineId())
                .isEqualTo("OPERATIONAL_RUN:" + OPERATIONAL_RUN))
            .verifyComplete();

        verify(port).findBaseline(
            PROJECT, EVALUATOR, BaselineMode.MANUAL_RUN, identity
        );
    }

    @Test
    void contaminatedGoldenAndThreePsuDesignEssBothHardBlockPreflight() {
        when(port.findEvidence(PROJECT, GOLDEN_REVISION))
            .thenReturn(Mono.just(golden("CONTAMINATED")));
        when(port.findEvidence(PROJECT, PRODUCTION_REVISION))
            .thenReturn(Mono.just(production(3.0)));
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.just(deterministicCard()));

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, pairRequest()))
            .assertNext(preflight -> {
                assertThat(preflight.eligible()).isFalse();
                assertThat(preflight.reasonCodes()).contains(
                    "GOLDEN_REVISION_CONTAMINATED",
                    "PRODUCTION_SAMPLE_INSUFFICIENT"
                );
                assertThat(preflight.evidence().get(1).effectiveSampleSize())
                    .isEqualTo(3.0);
                assertThat(preflight.evidence().get(1).remainingCount())
                    .isEqualTo(1);
            })
            .verifyComplete();
    }

    @Test
    void historicalPublishedBatchWithoutReadyPilotCannotBecomeProductionReady() {
        when(port.findEvidence(PROJECT, PRODUCTION_REVISION))
            .thenReturn(Mono.just(productionWithoutPilot()));
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.just(deterministicCard()));

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, pairRequest()))
            .assertNext(preflight -> {
                assertThat(preflight.eligible()).isFalse();
                assertThat(preflight.reasonCodes()).contains(
                    "PRODUCTION_READY_PILOT_SNAPSHOT_REQUIRED"
                );
                assertThat(preflight.evidence().get(1).labelStatus())
                    .isEqualTo("BLOCKED");
            })
            .verifyComplete();
    }

    @Test
    void manualRunCannotMasqueradeAsApprovalBaseline() {
        ManualRunIdentity identity = new ManualRunIdentity(
            ManualRunKind.OPERATIONAL_RUN, OPERATIONAL_RUN
        );
        when(port.findBaseline(
            PROJECT, EVALUATOR, BaselineMode.MANUAL_RUN, identity
        )).thenReturn(Mono.just(baseline));
        when(port.findRateCard(
            PROJECT, PUBLICATION, EVALUATOR, CANDIDATE_ID, NOW
        )).thenReturn(Mono.just(deterministicCard()));
        PreflightRequest request = new PreflightRequest(
            ComparisonType.PAIR, ComparisonPurpose.APPROVAL,
            BaselineMode.MANUAL_RUN, OPERATIONAL_RUN.toString(),
            CANDIDATE_ID, POLICY, GOLDEN_REVISION, PRODUCTION_REVISION
        );

        StepVerifier.create(service.preflight(PROJECT, EVALUATOR, request))
            .assertNext(preflight -> {
                assertThat(preflight.eligible()).isFalse();
                assertThat(preflight.reasonCodes()).contains(
                    "MANUAL_RUN_REPLAY_ON_SHARED_REVISIONS"
                );
            })
            .verifyComplete();
    }

    private PreflightRequest pairRequest() {
        return new PreflightRequest(
            ComparisonType.PAIR, ComparisonPurpose.APPROVAL,
            BaselineMode.PREVIOUS_APPROVED, null,
            CANDIDATE_ID, POLICY, GOLDEN_REVISION, PRODUCTION_REVISION
        );
    }

    private PolicyResolution policy() {
        MetricThreshold threshold = new MetricThreshold(
            MetricCode.F1, 0.80, 0.03, 0.03, 0.02, 0.02, 1, 1
        );
        TechnicalPolicy technical = new TechnicalPolicy(
            0.95, 0.90, 0.10, 0.0, 0.0, 0.02,
            0, 0, Map.of(MetricCode.LATENCY_P95_MS, 1500.0), true
        );
        StatisticalPolicy statistics = new StatisticalPolicy(
            0.05, 0.95, 0.80, 10_000, 42,
            0.80, 0.05, Map.of(MetricCode.F1, 0.05)
        );
        PolicyDraft draft = new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1, List.of(),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "NEGATIVE", "WARN", "POSITIVE",
                "REVIEW", "POSITIVE", "BLOCK", "POSITIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(MetricCode.F1, threshold), technical, statistics
        );
        return new PolicyResolution(
            POLICY, 1, HASH, true, TaskType.BINARY,
            mapper.valueToTree(draft)
        );
    }

    private static EvidenceResolution golden(String contaminationStatus) {
        return new EvidenceResolution(
            UUID.randomUUID(), GOLDEN_REVISION, "HELD_OUT", 4, HASH, true,
            null, null, null, null, null, null, null,
            null, null, null, null, null, contaminationStatus
        );
    }

    private static EvidenceResolution production(double ess) {
        return new EvidenceResolution(
            UUID.randomUUID(), PRODUCTION_REVISION,
            "PRODUCTION_MONITORING", 4, "d".repeat(64), true,
            UUID.randomUUID(), "PUBLISHED", "e".repeat(64), "f".repeat(64),
            4, 4, 0, ess, UUID.randomUUID(), "READY",
            "1".repeat(64), "1".repeat(64), "UNKNOWN"
        );
    }

    private static EvidenceResolution productionWithoutPilot() {
        return new EvidenceResolution(
            UUID.randomUUID(), PRODUCTION_REVISION,
            "PRODUCTION_MONITORING", 4, "d".repeat(64), true,
            UUID.randomUUID(), "PUBLISHED", "e".repeat(64), "f".repeat(64),
            4, 4, 0, 4.0, null, null, null, null, "UNKNOWN"
        );
    }

    private static RateCardResolution deterministicCard() {
        return new RateCardResolution(
            null, "NONE", "NONE", "USD",
            BigDecimal.ZERO, BigDecimal.ZERO, false
        );
    }
}
