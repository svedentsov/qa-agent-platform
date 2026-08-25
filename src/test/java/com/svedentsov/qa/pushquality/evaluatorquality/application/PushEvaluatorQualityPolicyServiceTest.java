package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyPort.StoredPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityPolicyService.MandatorySliceFloor;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.PolicyStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TechnicalPolicy;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.PRECONDITION_FAILED;
import static com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.UNPROCESSABLE_ENTITY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PushEvaluatorQualityPolicyServiceTest {

    private static final UUID PROJECT_ID = UUID.fromString(
        "10000000-0000-0000-0000-000000000001"
    );
    private static final UUID POLICY_ID = UUID.fromString(
        "20000000-0000-0000-0000-000000000001"
    );
    private static final Instant NOW = Instant.parse("2026-08-30T10:00:00Z");
    private static final String EVALUATOR = "TOV_TITLE_LENGTH";
    private final ObjectMapper mapper = new ObjectMapper();
    private PushEvaluatorQualityPolicyPort port;
    private PushEvaluatorQualityPolicyService service;

    @BeforeEach
    void setUp() {
        PushProjectScopeAuthorizer projects = mock(PushProjectScopeAuthorizer.class);
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        port = mock(PushEvaluatorQualityPolicyPort.class);
        RequestIdentity identity = RequestIdentity.authenticated(
            "qa-lead", "qa-lead-id", List.of("ROLE_QA_LEAD"),
            List.of(), List.of(PROJECT_ID.toString()), List.of()
        );
        when(projects.requireProjectAccess(PROJECT_ID)).thenReturn(Mono.just(identity));
        when(permissions.require(anyString())).thenReturn(Mono.empty());
        service = new PushEvaluatorQualityPolicyService(
            projects, permissions, port, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void createsCanonicalImmutableDraftWithDurableIdempotencyIdentity() {
        PolicyDraft draft = publishableDraft();
        when(port.createDraft(any())).thenAnswer(invocation -> {
            var command = invocation.getArgument(
                0,
                PushEvaluatorQualityPolicyPort.CreateDraft.class
            );
            return Mono.just(new StoredPolicy(
                command.id(), command.projectId(), command.evaluatorCode(), 1,
                PolicyStatus.DRAFT, command.taskType(), command.riskMode(),
                command.primaryMetric(), command.policy(), command.contentHash(),
                command.actorId(), command.now(), null, null
            ));
        });

        StepVerifier.create(service.createDraft(
                PROJECT_ID, EVALUATOR, draft,
                "policy-create-0001", UUID.randomUUID()
            ))
            .assertNext(policy -> {
                assertThat(policy.status()).isEqualTo(PolicyStatus.DRAFT);
                assertThat(policy.contentHash()).hasSize(64);
                assertThat(policy.authorId()).isEqualTo("qa-lead-id");
            })
            .verifyComplete();

        var capture = ArgumentCaptor.forClass(
            PushEvaluatorQualityPolicyPort.CreateDraft.class
        );
        verify(port).createDraft(capture.capture());
        assertThat(capture.getValue().idempotencyKeyHash()).hasSize(64);
        assertThat(capture.getValue().requestHash())
            .isEqualTo(capture.getValue().contentHash());
    }

    @Test
    void refusesPublishUntilBothSourcesAndMetricSpecificMdeAreConfigured() {
        PolicyDraft invalid = new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1,
            List.of(), Set.of(EvidenceSource.GOLDEN), Map.of(), Map.of(),
            technical(), statistics(Map.of())
        );
        String hash = new PushEvaluatorQualityCanonicalizer(mapper).sha256(invalid);
        when(port.find(PROJECT_ID, EVALUATOR, 1)).thenReturn(Mono.just(
            stored(invalid, hash)
        ));

        StepVerifier.create(service.publish(
                PROJECT_ID, EVALUATOR, 1, hash,
                "policy-publish-0001", UUID.randomUUID()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(UNPROCESSABLE_ENTITY);
            })
            .verify();
    }

    @Test
    void rejectsStaleIfMatchBeforePublishing() {
        PolicyDraft draft = publishableDraft();
        String hash = new PushEvaluatorQualityCanonicalizer(mapper).sha256(draft);
        when(port.find(PROJECT_ID, EVALUATOR, 1)).thenReturn(Mono.just(
            stored(draft, hash)
        ));

        StepVerifier.create(service.publish(
                PROJECT_ID, EVALUATOR, 1, "\"" + "f".repeat(64) + "\"",
                "policy-publish-0002", UUID.randomUUID()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(PRECONDITION_FAILED);
            })
            .verify();
    }

    @Test
    void duplicateMandatorySliceFloorCannotBePublished() {
        MetricThreshold threshold = threshold();
        MandatorySliceFloor riskSlice = new MandatorySliceFloor(
            "HIGH_RISK", Set.of(EvidenceSource.PRODUCTION),
            MetricCode.F1, threshold, 0.05
        );
        PolicyDraft invalid = new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1,
            List.of(),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "NEGATIVE", "WARN", "POSITIVE",
                "REVIEW", "POSITIVE", "BLOCK", "POSITIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(MetricCode.F1, threshold), technical(),
            statistics(Map.of(MetricCode.F1, 0.05)),
            List.of(riskSlice, riskSlice)
        );
        String hash = new PushEvaluatorQualityCanonicalizer(mapper)
            .sha256(invalid);
        when(port.find(PROJECT_ID, EVALUATOR, 1)).thenReturn(Mono.just(
            stored(invalid, hash)
        ));

        StepVerifier.create(service.publish(
                PROJECT_ID, EVALUATOR, 1, hash,
                "policy-publish-duplicate-slice", UUID.randomUUID()
            ))
            .expectErrorSatisfies(error -> {
                assertThat(error).isInstanceOf(PushQualityFailure.class);
                assertThat(((PushQualityFailure) error).kind())
                    .isEqualTo(UNPROCESSABLE_ENTITY);
                assertThat(error).hasMessageContaining(
                    "duplicate mandatory slice floor"
                );
            })
            .verify();
    }

    @Test
    void unsupportedTaskTypesRemainDraftOnlyAndNeverReachPublishPort() {
        for (TaskType taskType : List.of(
            TaskType.MULTICLASS, TaskType.SCORE, TaskType.HYBRID
        )) {
            PolicyDraft base = publishableDraft();
            PolicyDraft unsupported = new PolicyDraft(
                taskType, base.riskMode(), base.primaryMetric(),
                base.guardMetrics(), base.requiredSources(),
                base.outcomeMapping(), base.thresholds(),
                base.technicalPolicy(), base.statisticalPolicy(),
                base.mandatorySliceFloors()
            );
            String hash = new PushEvaluatorQualityCanonicalizer(mapper)
                .sha256(unsupported);
            when(port.find(PROJECT_ID, EVALUATOR, 1)).thenReturn(Mono.just(
                stored(unsupported, hash)
            ));

            StepVerifier.create(service.publish(
                    PROJECT_ID, EVALUATOR, 1, hash,
                    "policy-publish-unsupported-" + taskType.name(),
                    UUID.randomUUID()
                ))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(PushQualityFailure.class);
                    assertThat(error).hasMessage(
                        "POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED"
                    );
                })
                .verify();
        }
        verify(port, never()).publish(
            any(), anyString(), anyLong(), anyString(), anyString(),
            anyString(), anyString(), any(), any()
        );
    }

    @Test
    void publishedPolicyRequiresLatencyTokenAndCostHardSlos() {
        PolicyDraft base = publishableDraft();
        PolicyDraft missingCostAndTokens = new PolicyDraft(
            base.taskType(), base.riskMode(), base.primaryMetric(),
            base.guardMetrics(), base.requiredSources(), base.outcomeMapping(),
            base.thresholds(),
            new TechnicalPolicy(
                0.95, 0.90, 0.10, 0.0, 0.0, 0.02, 0, 0,
                Map.of(MetricCode.LATENCY_P95_MS, 1500.0), true
            ),
            base.statisticalPolicy(), base.mandatorySliceFloors()
        );
        String hash = new PushEvaluatorQualityCanonicalizer(mapper)
            .sha256(missingCostAndTokens);
        when(port.find(PROJECT_ID, EVALUATOR, 1)).thenReturn(Mono.just(
            stored(missingCostAndTokens, hash)
        ));

        StepVerifier.create(service.publish(
                PROJECT_ID, EVALUATOR, 1, hash,
                "policy-publish-missing-slos", UUID.randomUUID()
            ))
            .expectErrorSatisfies(error -> assertThat(error)
                .isInstanceOf(PushQualityFailure.class)
                .hasMessageContaining(
                    "PUBLISHED_POLICY_REQUIRES_LATENCY_TOKEN_COST_SLOS"
                ))
            .verify();
    }

    @Test
    void listsOnlyAfterProjectAndReadAuthorization() {
        when(port.list(PROJECT_ID, EVALUATOR)).thenReturn(Flux.empty());
        StepVerifier.create(service.list(PROJECT_ID, EVALUATOR)).verifyComplete();
        verify(port).list(PROJECT_ID, EVALUATOR);
    }

    private StoredPolicy stored(PolicyDraft draft, String hash) {
        return new StoredPolicy(
            POLICY_ID, PROJECT_ID, EVALUATOR, 1, PolicyStatus.DRAFT,
            draft.taskType(), draft.riskMode(), draft.primaryMetric(),
            mapper.valueToTree(draft), hash, "author", NOW, null, null
        );
    }

    private static PolicyDraft publishableDraft() {
        MetricThreshold threshold = threshold();
        return new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED, MetricCode.F1,
            List.of(MetricCode.PRECISION, MetricCode.RECALL),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "NEGATIVE",
                "WARN", "POSITIVE",
                "REVIEW", "POSITIVE",
                "BLOCK", "POSITIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(
                MetricCode.F1, threshold,
                MetricCode.PRECISION, threshold,
                MetricCode.RECALL, threshold
            ),
            technical(), statistics(Map.of(
                MetricCode.F1, 0.05,
                MetricCode.PRECISION, 0.05,
                MetricCode.RECALL, 0.05
            ))
        );
    }

    private static MetricThreshold threshold() {
        return new MetricThreshold(
            MetricCode.F1, 0.80, 0.03, 0.03, 0.02, 0.02, 30, 30
        );
    }

    private static TechnicalPolicy technical() {
        return new TechnicalPolicy(
            0.95, 0.90, 0.10,
            0.0, 0.0, 0.02,
            0, 0, Map.of(
                MetricCode.LATENCY_P95_MS, 1500.0,
                MetricCode.TOTAL_TOKENS, 100_000.0,
                MetricCode.COST, 1.0
            ), true
        );
    }

    private static StatisticalPolicy statistics(Map<MetricCode, Double> mde) {
        return new StatisticalPolicy(
            0.05, 0.95, 0.80, 10_000, 42,
            0.80, 0.05, mde
        );
    }
}
