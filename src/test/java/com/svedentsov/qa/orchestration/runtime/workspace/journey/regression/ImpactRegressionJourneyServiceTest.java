package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;
import static org.assertj.core.api.Assertions.assertThat;

class ImpactRegressionJourneyServiceTest {

    @Test
    void preparesAndPersistsAReadyPlanButDoesNotInventQualityMetrics() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = affected(diff, impact);
        TestRepository repository = new TestRepository();
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(diff),
            snapshot -> Mono.just(impact),
            (snapshot, resolvedImpact) -> Mono.just(affected),
            snapshot -> Mono.just(Optional.empty()),
            unusedGateway(),
            repository
        );

        StepVerifier.create(service.prepare(command()))
            .assertNext(assessment -> {
                assertThat(assessment.plan().status()).isEqualTo(PlanStatus.READY);
                assertThat(assessment.evaluation().status()).isEqualTo(EvaluationStatus.NOT_EVALUATED);
                assertThat(assessment.evaluation().reasonCode()).isEqualTo("ORACLE_MISSING");
                assertThat(assessment.assessmentHash())
                    .isEqualTo(RegressionHashing.assessmentHash(assessment));
                assertThat(repository.assessment.get()).isEqualTo(assessment);
            })
            .verifyComplete();
    }

    @Test
    void preservesNotEvaluatedWhenTheFrozenDiffLacksEvidence() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(false);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = affected(diff, impact);
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(diff),
            snapshot -> Mono.just(impact),
            (snapshot, resolvedImpact) -> Mono.just(affected),
            snapshot -> Mono.just(Optional.empty()),
            unusedGateway(),
            new TestRepository()
        );

        StepVerifier.create(service.prepare(command()))
            .assertNext(assessment -> {
                assertThat(assessment.plan().status()).isEqualTo(PlanStatus.NOT_EVALUATED);
                assertThat(assessment.plan().reasonCode()).isEqualTo("DIFF_EVIDENCE_MISSING");
                assertThat(assessment.evaluation().status()).isEqualTo(EvaluationStatus.NOT_EVALUATED);
                assertThat(assessment.evaluation().reasonCode()).isEqualTo("PLAN_NOT_EVALUATED");
            })
            .verifyComplete();
    }

    @Test
    void rejectsATamperedScmSnapshotBeforeImpactAnalysis() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot original = RegressionTestFixtures.diff(true);
        DiffSnapshot tampered = new DiffSnapshot(
            original.snapshotId(), original.workspaceId(), original.repositoryId(),
            original.base(), original.head(), original.mergeBaseCommit(), original.diffHash(),
            original.changedFiles(), original.evidence(), original.observedAt(),
            RegressionTestFixtures.sha("tampered-snapshot")
        );
        AtomicInteger impactCalls = new AtomicInteger();
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(tampered),
            snapshot -> {
                impactCalls.incrementAndGet();
                return Mono.empty();
            },
            (snapshot, impact) -> Mono.empty(),
            snapshot -> Mono.just(Optional.empty()),
            unusedGateway(),
            new TestRepository()
        );

        StepVerifier.create(service.prepare(command()))
            .expectErrorMatches(error -> error instanceof IllegalArgumentException
                && "SCM_SNAPSHOT_HASH_INVALID".equals(error.getMessage()))
            .verify();
        assertThat(impactCalls).hasValue(0);
    }

    @Test
    void executesCiAndPersistsOnlyTheAuthoritativelyRereadReceipt() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = affected(diff, impact);
        RegressionPlan plan = new RegressionSuitePrioritizer(properties).prioritize(diff, impact, affected);
        RegressionAssessment assessment = RegressionTestFixtures.assessment(plan, diff, impact, affected);
        AtomicReference<CiRunRequest> startedRequest = new AtomicReference<>();
        AtomicInteger authoritativeReads = new AtomicInteger();
        RegressionCiGateway gateway = new RegressionCiGateway() {
            @Override
            public String configurationHash() {
                return "c".repeat(64);
            }

            @Override
            public Mono<CiRunHandle> start(CiRunRequest request) {
                startedRequest.set(request);
                return Mono.just(new CiRunHandle(
                    "github-actions", "svedentsov/qa-agent-platform", "regression.yml", "9100", 1,
                    request.binding().bindingHash(), request.requestedAt().plusSeconds(1)
                ));
            }

            @Override
            public Mono<AuthoritativeCiRun> fetchAuthoritative(CiRunHandle handle) {
                authoritativeReads.incrementAndGet();
                CiRunRequest request = startedRequest.get();
                Instant startedAt = handle.acceptedAt().plusSeconds(1);
                Instant finishedAt = startedAt.plusSeconds(10);
                Instant fetchedAt = finishedAt.plusSeconds(1);
                String digest = RegressionTestFixtures.sha("ci-result-9100");
                EvidenceRef evidence = new EvidenceRef(
                    UUID.fromString("91000000-0000-0000-0000-000000000091"),
                    EvidenceKind.CI_RUN,
                    digest,
                    EvidenceIntegrity.VERIFIED,
                    "github-api",
                    "run:9100",
                    fetchedAt
                );
                return Mono.just(new AuthoritativeCiRun(
                    handle,
                    request.binding(),
                    request.orderedTestIds(),
                    CiOutcome.SUCCEEDED,
                    0,
                    startedAt,
                    finishedAt,
                    digest,
                    List.of(evidence),
                    fetchedAt
                ));
            }
        };
        TestRepository repository = new TestRepository();
        AtomicInteger approvalVerifications = new AtomicInteger();
        RegressionCiApprovalVerifierPort approvalVerifier = claim -> {
            approvalVerifications.incrementAndGet();
            return Mono.just(RegressionTestFixtures.verifiedCiApproval(claim));
        };
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(diff),
            snapshot -> Mono.just(impact),
            (snapshot, resolvedImpact) -> Mono.just(affected),
            snapshot -> Mono.just(Optional.empty()),
            gateway,
            approvalVerifier,
            repository
        );
        String scopeHash = RegressionTestFixtures.sha("workspace-scope");
        String ciConfigurationHash = gateway.configurationHash();
        UUID ciStepId = UUID.fromString("91000000-0000-0000-0000-000000000091");
        UUID ciRequestId = UUID.fromString("92000000-0000-0000-0000-000000000092");
        String ciIdempotencyKey = "ci:j2:service:1";
        ServerCiApprovalClaim approvalClaim = RegressionTestFixtures.ciApprovalClaim(
            assessment, scopeHash, ciConfigurationHash, ciStepId, ciRequestId, ciIdempotencyKey);
        CiExecutionCommand ciCommand = new CiExecutionCommand(
            RegressionTestFixtures.JOURNEY_ID,
            ciRequestId,
            UUID.fromString("93000000-0000-0000-0000-000000000093"),
            ciStepId,
            ciIdempotencyKey,
            scopeHash,
            ciConfigurationHash,
            assessment,
            approvalClaim,
            RegressionTestFixtures.NOW.plusSeconds(10)
        );

        StepVerifier.create(service.executeCi(ciCommand))
            .assertNext(receipt -> {
                assertThat(receipt.receiptHash()).isEqualTo(RegressionHashing.ciReceiptHash(receipt));
                RegressionIntegrity.requireCiReceipt(receipt);
                assertThat(repository.receipt.get()).isEqualTo(receipt);
            })
            .verifyComplete();
        assertThat(authoritativeReads).hasValue(1);
        assertThat(approvalVerifications).hasValue(1);
        assertThat(startedRequest.get().binding().assessmentHash()).isEqualTo(assessment.assessmentHash());
        assertThat(startedRequest.get().binding().approvalHash())
            .isEqualTo(RegressionHashing.ciApprovalHash(approvalClaim));
    }

    @Test
    void refusesCiBeforeCallingTheGatewayWhenTheTrustedApprovalVerifierIsMissing() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = affected(diff, impact);
        RegressionPlan plan = new RegressionSuitePrioritizer(properties).prioritize(diff, impact, affected);
        RegressionAssessment assessment = RegressionTestFixtures.assessment(plan, diff, impact, affected);
        AtomicInteger starts = new AtomicInteger();
        RegressionCiGateway gateway = countingGateway(starts);
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(diff),
            snapshot -> Mono.just(impact),
            (snapshot, resolvedImpact) -> Mono.just(affected),
            snapshot -> Mono.just(Optional.empty()),
            gateway,
            null,
            new TestRepository()
        );
        CiExecutionCommand command = ciCommand(assessment, gateway.configurationHash());

        StepVerifier.create(service.executeCi(command))
            .expectErrorMatches(error -> error instanceof IllegalStateException
                && "J2_TRUSTED_CI_APPROVAL_VERIFIER_MISSING".equals(error.getMessage()))
            .verify();

        assertThat(starts).hasValue(0);
    }

    @Test
    void refusesCiWhenVerifierReturnsAnotherServerClaim() {
        RegressionJourneyProperties properties = new RegressionJourneyProperties();
        DiffSnapshot diff = RegressionTestFixtures.diff(true);
        ChangeImpact impact = RegressionTestFixtures.impact(diff, true, false);
        AffectedTestSet affected = affected(diff, impact);
        RegressionPlan plan = new RegressionSuitePrioritizer(properties).prioritize(diff, impact, affected);
        RegressionAssessment assessment = RegressionTestFixtures.assessment(plan, diff, impact, affected);
        AtomicInteger starts = new AtomicInteger();
        RegressionCiGateway gateway = countingGateway(starts);
        CiExecutionCommand command = ciCommand(assessment, gateway.configurationHash());
        ServerCiApprovalClaim original = command.approvalClaim();
        ServerCiApprovalClaim altered = new ServerCiApprovalClaim(
            original.approvalId(), original.target(), "another-authority", original.approvedBy(),
            original.approvalTokenHash(), original.evidence(), original.approvedAt(), original.expiresAt());
        RegressionCiApprovalVerifierPort verifier = ignored -> Mono.just(
            RegressionTestFixtures.verifiedCiApproval(altered));
        ImpactRegressionJourneyService service = service(
            properties,
            request -> Mono.just(diff),
            snapshot -> Mono.just(impact),
            (snapshot, resolvedImpact) -> Mono.just(affected),
            snapshot -> Mono.just(Optional.empty()),
            gateway,
            verifier,
            new TestRepository()
        );

        StepVerifier.create(service.executeCi(command))
            .expectErrorMatches(error -> error instanceof IllegalArgumentException
                && "REGRESSION_CI_APPROVAL_INTEGRITY_INVALID".equals(error.getMessage()))
            .verify();

        assertThat(starts).hasValue(0);
    }

    private AffectedTestSet affected(DiffSnapshot diff, ChangeImpact impact) {
        return RegressionTestFixtures.affected(
            diff,
            impact,
            List.of(
                RegressionTestFixtures.test(
                    "test:orders", RiskLevel.HIGH, Set.of(SelectionReason.DIRECT_FILE_MAPPING), true
                ),
                RegressionTestFixtures.test(
                    "test:contract-orders", RiskLevel.CRITICAL, Set.of(SelectionReason.CONTRACT_MAPPING), true
                )
            ),
            List.of()
        );
    }

    private PrepareCommand command() {
        return new PrepareCommand(
            RegressionTestFixtures.JOURNEY_ID,
            RegressionTestFixtures.WORKSPACE_ID,
            "repo/main",
            "main",
            RegressionTestFixtures.BASE_COMMIT,
            "feature/j2",
            RegressionTestFixtures.HEAD_COMMIT,
            "e".repeat(64),
            "prepare:j2:service:1",
            RegressionTestFixtures.NOW
        );
    }

    private CiExecutionCommand ciCommand(RegressionAssessment assessment, String ciConfigurationHash) {
        String scopeHash = RegressionTestFixtures.sha("workspace-scope");
        UUID ciStepId = UUID.fromString("91000000-0000-0000-0000-000000000091");
        UUID ciRequestId = UUID.fromString("92000000-0000-0000-0000-000000000092");
        String ciIdempotencyKey = "ci:j2:service:test";
        ServerCiApprovalClaim claim = RegressionTestFixtures.ciApprovalClaim(
            assessment, scopeHash, ciConfigurationHash, ciStepId, ciRequestId, ciIdempotencyKey);
        return new CiExecutionCommand(
            assessment.journeyId(),
            ciRequestId,
            UUID.fromString("93000000-0000-0000-0000-000000000093"),
            ciStepId,
            ciIdempotencyKey,
            scopeHash,
            ciConfigurationHash,
            assessment,
            claim,
            RegressionTestFixtures.NOW.plusSeconds(10)
        );
    }

    private RegressionCiGateway countingGateway(AtomicInteger starts) {
        return new RegressionCiGateway() {
            @Override
            public String configurationHash() {
                return RegressionTestFixtures.sha("ci-counting-gateway");
            }

            @Override
            public Mono<CiRunHandle> start(CiRunRequest request) {
                starts.incrementAndGet();
                return Mono.empty();
            }

            @Override
            public Mono<AuthoritativeCiRun> fetchAuthoritative(CiRunHandle handle) {
                return Mono.error(new AssertionError("Authoritative CI must not be read"));
            }
        };
    }

    private ImpactRegressionJourneyService service(
        RegressionJourneyProperties properties,
        RegressionScmPort scm,
        RegressionImpactAnalyzerPort analyzer,
        AffectedTestResolverPort resolver,
        RegressionOraclePort oracle,
        RegressionCiGateway gateway,
        RegressionJourneyRepository repository
    ) {
        return service(properties, scm, analyzer, resolver, oracle, gateway,
            claim -> Mono.just(RegressionTestFixtures.verifiedCiApproval(claim)), repository);
    }

    private ImpactRegressionJourneyService service(
        RegressionJourneyProperties properties,
        RegressionScmPort scm,
        RegressionImpactAnalyzerPort analyzer,
        AffectedTestResolverPort resolver,
        RegressionOraclePort oracle,
        RegressionCiGateway gateway,
        RegressionCiApprovalVerifierPort approvalVerifier,
        RegressionJourneyRepository repository
    ) {
        return new ImpactRegressionJourneyService(
            scm,
            analyzer,
            resolver,
            oracle,
            new RegressionSuitePrioritizer(properties),
            new RegressionSelectionEvaluator(properties),
            gateway,
            approvalVerifier,
            new RegressionCiReceiptVerifier(properties),
            repository
        );
    }

    private RegressionCiGateway unusedGateway() {
        return new RegressionCiGateway() {
            @Override
            public String configurationHash() {
                return "c".repeat(64);
            }

            @Override
            public Mono<CiRunHandle> start(CiRunRequest request) {
                return Mono.error(new AssertionError("CI не должен запускаться при подготовке плана"));
            }

            @Override
            public Mono<AuthoritativeCiRun> fetchAuthoritative(CiRunHandle handle) {
                return Mono.error(new AssertionError("CI не должен читаться при подготовке плана"));
            }
        };
    }

    private static final class TestRepository implements RegressionJourneyRepository {
        private final AtomicReference<RegressionAssessment> assessment = new AtomicReference<>();
        private final AtomicReference<VerifiedCiReceipt> receipt = new AtomicReference<>();

        @Override
        public Mono<RegressionAssessment> appendAssessment(RegressionAssessment value) {
            assessment.set(value);
            return Mono.just(value);
        }

        @Override
        public Mono<VerifiedCiReceipt> appendCiReceipt(
            UUID journeyId,
            String idempotencyKey,
            VerifiedCiReceipt value
        ) {
            receipt.set(value);
            return Mono.just(value);
        }
    }
}
