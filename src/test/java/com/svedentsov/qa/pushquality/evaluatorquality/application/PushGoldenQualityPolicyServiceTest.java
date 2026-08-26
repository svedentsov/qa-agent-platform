package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.PublishRecommendedPolicies;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.RecommendedPolicyPublication;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenQualityPolicyService.PolicyAction;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_POLICY_MANAGE;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushGoldenQualityPolicyServiceTest {

    private static final UUID PROJECT = UUID.fromString(
        "76200000-0000-4000-8000-000000000001"
    );
    private static final UUID PUBLICATION = UUID.fromString(
        "76200000-0000-4000-8000-000000000002"
    );
    private static final UUID PROFILE = UUID.fromString(
        "76200000-0000-4000-8000-000000000003"
    );
    private static final Instant NOW = Instant.parse("2026-09-01T04:00:00Z");

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private PushProjectScopeAuthorizer projects;
    private PermissionDecisionService permissions;
    private PushGoldenProgramPort programs;
    private PushEvaluatorQualityPolicyPort policies;
    private PushGoldenQualityPolicyService service;

    @BeforeEach
    void setUp() {
        projects = mock(PushProjectScopeAuthorizer.class);
        permissions = mock(PermissionDecisionService.class);
        programs = mock(PushGoldenProgramPort.class);
        policies = mock(PushEvaluatorQualityPolicyPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "quality-owner",
            "76200000-0000-4000-8000-000000000099",
            List.of("ROLE_QA_LEAD"), List.of(),
            List.of(PROJECT.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT)).thenReturn(Mono.just(identity));
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ))
            .thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_POLICY_MANAGE))
            .thenReturn(Mono.empty());
        when(programs.findPublication(PROJECT, PUBLICATION))
            .thenReturn(Mono.just(publication()));
        service = new PushGoldenQualityPolicyService(
            projects, permissions, programs, policies, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void buildsOneExactRiskAwarePlanWithoutWritingPolicies() {
        var balanced = candidate(
            "TOV_SIMPLE_LANGUAGE", "STYLE", uuid(11)
        );
        var fnSensitive = candidate(
            "TOV_SENSITIVE_INFERENCE_DISCLOSURE", "PRIVACY", uuid(12)
        );
        var fpSensitive = candidate(
            "TOV_PERSONALIZATION_CONFIDENCE", "PERSONALIZATION", uuid(13)
        );
        when(programs.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(balanced, fnSensitive, fpSensitive));

        var balancedDraft = PushGoldenQualityPolicyService.recommendedPolicy(
            balanced.evaluatorCode(), RiskMode.BALANCED
        );
        String balancedHash = new PushEvaluatorQualityCanonicalizer(mapper)
            .sha256(balancedDraft);
        when(policies.findPublished(PROJECT, balanced.evaluatorCode()))
            .thenReturn(Mono.just(stored(
                balanced.evaluatorCode(), balancedDraft, balancedHash, uuid(21)
            )));
        when(policies.findPublished(PROJECT, fnSensitive.evaluatorCode()))
            .thenReturn(Mono.empty());
        when(policies.findPublished(PROJECT, fpSensitive.evaluatorCode()))
            .thenReturn(Mono.just(stored(
                fpSensitive.evaluatorCode(), balancedDraft,
                "f".repeat(64), uuid(22)
            )));

        StepVerifier.create(service.plan(PROJECT, PUBLICATION))
            .assertNext(plan -> {
                assertThat(plan.status()).isEqualTo("READY_TO_PUBLISH");
                assertThat(plan.evaluatorCount()).isEqualTo(3);
                assertThat(plan.keepCount()).isOne();
                assertThat(plan.createCount()).isOne();
                assertThat(plan.replaceCount()).isOne();
                assertThat(plan.currentPolicyCount()).isEqualTo(2);
                assertThat(plan.policySetHash()).matches("[0-9a-f]{64}");
                assertThat(plan.riskModeCounts()).containsEntry(
                    RiskMode.BALANCED, 1
                ).containsEntry(RiskMode.FN_SENSITIVE, 1)
                    .containsEntry(RiskMode.FP_SENSITIVE, 1);
                assertThat(plan.standard().anyCoverageDropBlocks()).isTrue();
                assertThat(plan.standard().coverageFloor()).isEqualTo(0.95);
                assertThat(plan.standard().minimumPositiveExamples())
                    .isEqualTo(60);
                assertThat(plan.recommendations()).extracting(
                    PushGoldenQualityPolicyService.PolicyRecommendation::action
                ).containsExactly(
                    PolicyAction.REPLACE, PolicyAction.CREATE,
                    PolicyAction.KEEP
                );
            })
            .verifyComplete();

        verify(policies, never()).publishRecommended(any());
    }

    @Test
    void recommendedPoliciesTrackAccuracyF1FpFnAndBlockTechnicalDrops() {
        var balanced = PushGoldenQualityPolicyService.recommendedPolicy(
            "TOV_SIMPLE_LANGUAGE", RiskMode.BALANCED
        );
        var fnSensitive = PushGoldenQualityPolicyService.recommendedPolicy(
            "TOV_SENSITIVE_INFERENCE_DISCLOSURE", RiskMode.FN_SENSITIVE
        );
        var fpSensitive = PushGoldenQualityPolicyService.recommendedPolicy(
            "TOV_PERSONALIZATION_CONFIDENCE", RiskMode.FP_SENSITIVE
        );

        assertThat(balanced.primaryMetric()).isEqualTo(MetricCode.F1);
        assertThat(balanced.guardMetrics()).contains(
            MetricCode.ACCURACY, MetricCode.PRECISION, MetricCode.RECALL,
            MetricCode.FALSE_POSITIVE_RATE, MetricCode.FALSE_NEGATIVE_RATE
        );
        assertThat(fnSensitive.primaryMetric()).isEqualTo(MetricCode.F_BETA);
        assertThat(fnSensitive.thresholds().get(MetricCode.RECALL)
            .absoluteFloor()).isEqualTo(0.90);
        assertThat(fnSensitive.thresholds().get(MetricCode.FALSE_NEGATIVE_RATE)
            .absoluteFloor()).isEqualTo(0.10);
        assertThat(fpSensitive.thresholds().get(MetricCode.PRECISION)
            .absoluteFloor()).isEqualTo(0.90);
        assertThat(fpSensitive.thresholds().get(MetricCode.FALSE_POSITIVE_RATE)
            .absoluteFloor()).isEqualTo(0.10);
        assertThat(balanced.technicalPolicy().allowedCoverageDrop()).isZero();
        assertThat(balanced.technicalPolicy().allowedDecisionCoverageDrop())
            .isZero();
        assertThat(balanced.technicalPolicy().unexpectedErrorCeiling()).isZero();
        assertThat(balanced.technicalPolicy().hardSlos().keySet()).contains(
            MetricCode.LATENCY_P95_MS, MetricCode.TOTAL_TOKENS,
            MetricCode.COST
        );
        assertThat(balanced.numericOutcomeMapping().threshold()).isEqualTo(0.75);
        assertThat(balanced.numericOutcomeMapping().belowThreshold())
            .isEqualTo("POSITIVE");
        assertThat(balanced.numericOutcomeMapping().atOrAboveThreshold())
            .isEqualTo("NEGATIVE");
    }

    @Test
    void publishesOnlyTheExactConfirmedSetThroughOneAtomicPortCommand() {
        var first = candidate("TOV_SIMPLE_LANGUAGE", "STYLE", uuid(31));
        var second = candidate(
            "TOV_SENSITIVE_INFERENCE_DISCLOSURE", "PRIVACY", uuid(32)
        );
        when(programs.listActiveLlmEvaluators(PROJECT, PUBLICATION))
            .thenReturn(Flux.just(first, second));
        when(policies.findPublished(PROJECT, first.evaluatorCode()))
            .thenReturn(Mono.empty());
        when(policies.findPublished(PROJECT, second.evaluatorCode()))
            .thenReturn(Mono.empty());

        String setHash = service.plan(PROJECT, PUBLICATION).block().policySetHash();
        when(policies.publishRecommended(any())).thenAnswer(invocation -> {
            PublishRecommendedPolicies command = invocation.getArgument(0);
            List<StoredPolicy> stored = command.mutations().stream()
                .map(value -> new StoredPolicy(
                    value.id(), PROJECT, value.evaluatorCode(), 1,
                    PolicyStatus.PUBLISHED, value.taskType(), value.riskMode(),
                    value.primaryMetric(), value.policy(), value.contentHash(),
                    "quality-owner", NOW, NOW, null
                )).toList();
            return Mono.just(new RecommendedPolicyPublication(stored, false));
        });

        StepVerifier.create(service.publish(
                PROJECT, PUBLICATION, '"' + setHash + '"',
                PushGoldenQualityPolicyService.CONFIRMATION,
                "golden-policy-command-0001", uuid(90)
            ))
            .assertNext(result -> {
                assertThat(result.evaluatorCount()).isEqualTo(2);
                assertThat(result.createdCount()).isEqualTo(2);
                assertThat(result.replacedCount()).isZero();
                assertThat(result.unchangedCount()).isZero();
                assertThat(result.publishedNowCount()).isEqualTo(2);
                assertThat(result.publishedPolicyVersionIds()).hasSize(2);
                assertThat(result.policySetHash()).isEqualTo(setHash);
            })
            .verifyComplete();

        ArgumentCaptor<PublishRecommendedPolicies> command =
            ArgumentCaptor.forClass(PublishRecommendedPolicies.class);
        verify(policies).publishRecommended(command.capture());
        assertThat(command.getValue().mutations()).hasSize(2);
        assertThat(command.getValue().mutations()).allSatisfy(value -> {
            assertThat(value.expectedPublishedPolicyId()).isNull();
            assertThat(value.publishRequestHash()).matches("[0-9a-f]{64}");
        });
    }

    private PushGoldenProgramPort.ProfilePublication publication() {
        return new PushGoldenProgramPort.ProfilePublication(
            PUBLICATION, PROJECT, PROFILE, 38, "a".repeat(64),
            3, mapper.createArrayNode(), NOW.minusSeconds(60)
        );
    }

    private PushGoldenProgramPort.EvaluatorCandidate candidate(
        String code,
        String family,
        UUID versionId
    ) {
        var binding = mapper.createObjectNode()
            .put("evaluatorVersionId", versionId.toString());
        return new PushGoldenProgramPort.EvaluatorCandidate(
            code, code, family, versionId, 10,
            versionId, 10, "b".repeat(64), "c".repeat(64),
            "NO_CONTEXT_REQUIRED", binding, null, 0
        );
    }

    private StoredPolicy stored(
        String evaluatorCode,
        PushEvaluatorQualityPolicyService.PolicyDraft draft,
        String hash,
        UUID id
    ) {
        return new StoredPolicy(
            id, PROJECT, evaluatorCode, 1, PolicyStatus.PUBLISHED,
            TaskType.BINARY, draft.riskMode(), draft.primaryMetric(),
            mapper.valueToTree(draft), hash, "quality-owner",
            NOW.minusSeconds(120), NOW.minusSeconds(60), null
        );
    }

    private static UUID uuid(int suffix) {
        return UUID.fromString(
            "76200000-0000-4000-8000-" + String.format("%012d", suffix)
        );
    }
}
