package com.svedentsov.qa.orchestration.runtime.workspace.journey.regression;

import reactor.core.publisher.Mono;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.regression.RegressionContracts.*;

/** Сквозной прикладной срез J2 без зависимости от реализации SCM, CI или route provider. */
public final class ImpactRegressionJourneyService {

    private final RegressionScmPort scm;
    private final RegressionImpactAnalyzerPort impactAnalyzer;
    private final AffectedTestResolverPort testResolver;
    private final RegressionOraclePort oracle;
    private final RegressionSuitePrioritizer prioritizer;
    private final RegressionSelectionEvaluator evaluator;
    private final RegressionCiGateway ciGateway;
    private final RegressionCiApprovalVerifierPort ciApprovalVerifier;
    private final RegressionCiReceiptVerifier ciVerifier;
    private final RegressionJourneyRepository repository;

    public ImpactRegressionJourneyService(
        RegressionScmPort scm,
        RegressionImpactAnalyzerPort impactAnalyzer,
        AffectedTestResolverPort testResolver,
        RegressionOraclePort oracle,
        RegressionSuitePrioritizer prioritizer,
        RegressionSelectionEvaluator evaluator,
        RegressionCiGateway ciGateway,
        RegressionCiApprovalVerifierPort ciApprovalVerifier,
        RegressionCiReceiptVerifier ciVerifier,
        RegressionJourneyRepository repository
    ) {
        this.scm = Objects.requireNonNull(scm, "scm");
        this.impactAnalyzer = Objects.requireNonNull(impactAnalyzer, "impactAnalyzer");
        this.testResolver = Objects.requireNonNull(testResolver, "testResolver");
        this.oracle = Objects.requireNonNull(oracle, "oracle");
        this.prioritizer = Objects.requireNonNull(prioritizer, "prioritizer");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.ciGateway = ciGateway;
        this.ciApprovalVerifier = ciApprovalVerifier;
        this.ciVerifier = Objects.requireNonNull(ciVerifier, "ciVerifier");
        this.repository = Objects.requireNonNull(repository, "repository");
    }

    public Mono<RegressionAssessment> prepare(PrepareCommand command) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        ScmDiffRequest request = new ScmDiffRequest(
            value.workspaceId(), value.repositoryId(), value.baseRef(), value.baseCommit(),
            value.headRef(), value.headCommit(), value.contextEvidenceHash(), value.requestedAt()
        );
        return scm.freeze(request)
            .switchIfEmpty(Mono.error(new IllegalStateException("SCM_SNAPSHOT_MISSING")))
            .map(snapshot -> validateDiff(value, snapshot))
            .flatMap(snapshot -> impactAnalyzer.analyze(snapshot)
                .switchIfEmpty(Mono.error(new IllegalStateException("CHANGE_IMPACT_MISSING")))
                .map(impact -> validateImpact(snapshot, impact))
                .flatMap(impact -> testResolver.resolve(snapshot, impact)
                    .switchIfEmpty(Mono.error(new IllegalStateException("AFFECTED_TEST_SET_MISSING")))
                    .map(affected -> validateAffected(snapshot, impact, affected))
                    .flatMap(affected -> prepareVerified(value, snapshot, impact, affected))));
    }

    /** Builds and persists a plan from artifacts already verified by previous durable J2 steps. */
    public Mono<RegressionAssessment> prepareVerified(
        PrepareCommand command,
        DiffSnapshot snapshot,
        ChangeImpact impact,
        AffectedTestSet affected
    ) {
        PrepareCommand value = Objects.requireNonNull(command, "command");
        DiffSnapshot verifiedSnapshot = validateDiff(value, Objects.requireNonNull(snapshot, "snapshot"));
        ChangeImpact verifiedImpact = validateImpact(
            verifiedSnapshot, Objects.requireNonNull(impact, "impact"));
        AffectedTestSet verifiedAffected = validateAffected(
            verifiedSnapshot, verifiedImpact, Objects.requireNonNull(affected, "affected"));
        return prepareAssessment(value, verifiedSnapshot, verifiedImpact, verifiedAffected)
            .flatMap(expected -> repository.appendAssessment(expected)
                .switchIfEmpty(Mono.error(new IllegalStateException("REGRESSION_ASSESSMENT_NOT_STORED")))
                .map(stored -> requireSameAssessment(expected, stored)));
    }

    public Mono<VerifiedCiReceipt> executeCi(CiExecutionCommand command) {
        return Mono.defer(() -> {
            CiExecutionCommand value = Objects.requireNonNull(command, "command");
            validateAssessment(value.assessment());
            if (ciApprovalVerifier == null) {
                return Mono.error(new IllegalStateException("J2_TRUSTED_CI_APPROVAL_VERIFIER_MISSING"));
            }
            if (ciGateway == null) {
                return Mono.error(new IllegalStateException("J2_TRUSTED_CI_GATEWAY_MISSING"));
            }
            if (!value.ciConfigurationHash().equals(ciGateway.configurationHash())) {
                return Mono.error(new IllegalArgumentException("CI_CONFIGURATION_BINDING_MISMATCH"));
            }

            Mono<VerifiedCiApproval> verification;
            try {
                verification = ciApprovalVerifier.verify(value.approvalClaim());
            } catch (RuntimeException error) {
                return Mono.error(approvalRejected(error));
            }
            if (verification == null) {
                return Mono.error(new IllegalStateException("CI_APPROVAL_VERIFIER_RETURNED_NO_STREAM"));
            }
            return verification
                .switchIfEmpty(Mono.error(approvalRejected(null)))
                .onErrorMap(error -> error instanceof IllegalStateException
                    && "CI_APPROVAL_REJECTED".equals(error.getMessage())
                    ? error : approvalRejected(error))
                .map(approval -> {
                    RegressionIntegrity.requireCiApproval(value, approval);
                    return approval;
                })
                .flatMap(approval -> executeApprovedCi(value, approval));
        });
    }

    private Mono<VerifiedCiReceipt> executeApprovedCi(
        CiExecutionCommand command,
        VerifiedCiApproval approval
    ) {
        CiRunRequest request = ciVerifier.request(command, approval);
        return ciGateway.start(request)
            .switchIfEmpty(Mono.error(new IllegalStateException("CI_RUN_NOT_ACCEPTED")))
            .flatMap(handle -> ciGateway.fetchAuthoritative(handle)
                .switchIfEmpty(Mono.error(new IllegalStateException("CI_AUTHORITATIVE_RECEIPT_MISSING")))
                .map(authoritative -> ciVerifier.verify(command, approval, request, handle, authoritative)))
            .flatMap(expected -> repository.appendCiReceipt(
                    command.journeyId(), command.idempotencyKey(), expected)
                .switchIfEmpty(Mono.error(new IllegalStateException("REGRESSION_CI_RECEIPT_NOT_STORED")))
                .map(stored -> requireSameReceipt(expected, stored)));
    }

    private IllegalStateException approvalRejected(Throwable cause) {
        return new IllegalStateException("CI_APPROVAL_REJECTED", cause);
    }

    private Mono<RegressionAssessment> prepareAssessment(
        PrepareCommand command,
        DiffSnapshot snapshot,
        ChangeImpact impact,
        AffectedTestSet affected
    ) {
        RegressionPlan plan = prioritizer.prioritize(snapshot, impact, affected);
        return oracle.find(snapshot)
            .defaultIfEmpty(Optional.empty())
            .map(optionalOracle -> evaluator.evaluate(plan, optionalOracle))
            .map(evaluation -> assessment(command, snapshot, impact, affected, plan, evaluation));
    }

    private RegressionAssessment assessment(
        PrepareCommand command,
        DiffSnapshot snapshot,
        ChangeImpact impact,
        AffectedTestSet affected,
        RegressionPlan plan,
        RegressionEvaluation evaluation
    ) {
        RegressionAssessment unhashed = new RegressionAssessment(
            command.journeyId(), command.workspaceId(), command.idempotencyKey(),
            snapshot, impact, affected, plan, evaluation, snapshot.observedAt(), "0".repeat(64)
        );
        return new RegressionAssessment(
            unhashed.journeyId(), unhashed.workspaceId(), unhashed.idempotencyKey(),
            unhashed.diff(), unhashed.impact(), unhashed.affectedTests(), unhashed.plan(),
            unhashed.evaluation(), unhashed.createdAt(), RegressionHashing.assessmentHash(unhashed)
        );
    }

    private DiffSnapshot validateDiff(PrepareCommand command, DiffSnapshot snapshot) {
        if (!snapshot.workspaceId().equals(command.workspaceId())
            || !snapshot.repositoryId().equals(command.repositoryId())
            || !snapshot.base().ref().equals(command.baseRef())
            || !snapshot.base().commitHash().equals(command.baseCommit())
            || !snapshot.head().ref().equals(command.headRef())
            || !snapshot.head().commitHash().equals(command.headCommit())) {
            throw new IllegalArgumentException("SCM_SNAPSHOT_BINDING_MISMATCH");
        }
        if (snapshot.observedAt().isBefore(command.requestedAt())) {
            throw new IllegalArgumentException("SCM_SNAPSHOT_IS_STALE");
        }
        if (!RegressionHashing.diffSnapshotHash(snapshot).equals(snapshot.snapshotHash())) {
            throw new IllegalArgumentException("SCM_SNAPSHOT_HASH_INVALID");
        }
        return snapshot;
    }

    private ChangeImpact validateImpact(DiffSnapshot snapshot, ChangeImpact impact) {
        if (!impact.diffSnapshotHash().equals(snapshot.snapshotHash())) {
            throw new IllegalArgumentException("CHANGE_IMPACT_BINDING_MISMATCH");
        }
        if (!RegressionHashing.impactHash(impact).equals(impact.impactHash())) {
            throw new IllegalArgumentException("CHANGE_IMPACT_HASH_INVALID");
        }
        Set<String> changedPaths = new HashSet<>(snapshot.changedFiles().stream().map(ChangedFile::path).toList());
        boolean foreignPath = impact.targets().stream().flatMap(target -> target.changedPaths().stream())
            .anyMatch(path -> !changedPaths.contains(path));
        foreignPath = foreignPath || impact.unknownAreas().stream().flatMap(area -> area.changedPaths().stream())
            .anyMatch(path -> !changedPaths.contains(path));
        if (foreignPath) {
            throw new IllegalArgumentException("CHANGE_IMPACT_PATH_OUTSIDE_DIFF");
        }
        return impact;
    }

    private AffectedTestSet validateAffected(
        DiffSnapshot snapshot,
        ChangeImpact impact,
        AffectedTestSet affected
    ) {
        if (!affected.diffSnapshotHash().equals(snapshot.snapshotHash())
            || !affected.impactHash().equals(impact.impactHash())) {
            throw new IllegalArgumentException("AFFECTED_TEST_SET_BINDING_MISMATCH");
        }
        if (!RegressionHashing.affectedTestSetHash(affected).equals(affected.testSetHash())) {
            throw new IllegalArgumentException("AFFECTED_TEST_SET_HASH_INVALID");
        }
        Set<String> targetIds = new HashSet<>(impact.targets().stream().map(ImpactTarget::targetId).toList());
        if (affected.tests().stream().flatMap(test -> test.impactTargetIds().stream())
            .anyMatch(id -> !targetIds.contains(id))) {
            throw new IllegalArgumentException("AFFECTED_TEST_TARGET_UNKNOWN");
        }
        return affected;
    }

    private void validateAssessment(RegressionAssessment assessment) {
        RegressionIntegrity.requireAssessment(assessment);
    }

    private RegressionAssessment requireSameAssessment(
        RegressionAssessment expected,
        RegressionAssessment stored
    ) {
        if (!expected.equals(stored)) {
            throw new IllegalStateException("REGRESSION_ASSESSMENT_STORAGE_MISMATCH");
        }
        return stored;
    }

    private VerifiedCiReceipt requireSameReceipt(VerifiedCiReceipt expected, VerifiedCiReceipt stored) {
        if (!expected.equals(stored)) {
            throw new IllegalStateException("REGRESSION_CI_RECEIPT_STORAGE_MISMATCH");
        }
        return stored;
    }
}
