package com.svedentsov.qa.orchestration.runtime.workspace.journey.qaassistant;

import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.*;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyHashing;
import com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.ReproductionPlannerPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.workspace.journey.defect.DefectJourneyContracts.NO_HASH;

/** Builds the exact, immutable recipe that a tester can reproduce in the platform TMS. */
@Component
public final class DeterministicJ3ReproductionPlanner implements ReproductionPlannerPort {

    static final String RUNNER_PROFILE = "platform-tms:exact-manual-run";

    private final OrchestrationTimeSource timeSource;

    public DeterministicJ3ReproductionPlanner(OrchestrationTimeSource timeSource) {
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
    }

    @Override
    public Mono<Optional<ReproductionRecipe>> plan(
            DataScope scope,
            VerifiedRunReceipt originalRun,
            List<FailureCluster> clusters,
            RootCauseAssessment rootCause
    ) {
        DataScope exactScope = Objects.requireNonNull(scope, "scope");
        VerifiedRunReceipt original = Objects.requireNonNull(originalRun, "originalRun");
        List<FailureCluster> exactClusters = List.copyOf(Objects.requireNonNull(clusters, "clusters"));
        RootCauseAssessment cause = Objects.requireNonNull(rootCause, "rootCause");
        if (!exactScope.scopeHash().equals(original.binding().scopeHash())
                || !exactScope.scopeHash().equals(cause.scopeHash())
                || !original.receiptHash().equals(cause.originalRunReceiptHash())) {
            return Mono.error(new SecurityException("J3_REPRODUCTION_PLAN_SCOPE_MISMATCH"));
        }
        List<String> clusterHashes = exactClusters.stream()
                .map(FailureCluster::clusterHash).sorted().toList();
        if (!clusterHashes.equals(cause.clusterHashes())) {
            return Mono.error(new SecurityException("J3_REPRODUCTION_PLAN_CLUSTER_MISMATCH"));
        }
        if (cause.status() != CauseStatus.ESTABLISHED) {
            return Mono.just(Optional.empty());
        }

        List<String> targetTests = exactClusters.stream()
                .flatMap(cluster -> cluster.testIds().stream())
                .distinct().sorted().toList();
        if (targetTests.isEmpty()) {
            return Mono.just(Optional.empty());
        }
        Instant createdAt = later(timeSource.now(), cause.assessedAt());
        String environmentHash = J3JourneyEvidenceHashing.sha256(String.join("|",
                "j3-reproduction-environment-v1",
                original.binding().configurationHash(),
                original.binding().commitHash()));
        String inputBundleHash = J3JourneyEvidenceHashing.sha256(String.join("|",
                "j3-reproduction-input-v1",
                original.receiptHash(),
                cause.assessmentHash(),
                original.binding().selectedTestSetHash(),
                String.join(",", targetTests)));
        String evidenceHash = J3JourneyEvidenceHashing.sha256(String.join("|",
                "j3-reproduction-plan-evidence-v1",
                exactScope.scopeHash(), original.resultDigest(), cause.assessmentHash(),
                environmentHash, inputBundleHash));
        EvidenceRef evidence = new EvidenceRef(
                stableId("j3-reproduction-plan-evidence", original.receiptHash(), cause.assessmentHash()),
                exactScope.scopeHash(), EvidenceKind.REPRODUCTION_PLAN, evidenceHash,
                EvidenceIntegrity.VERIFIED, "platform-tms-reproduction-planner",
                original.locator().externalRunId(), createdAt);
        ReproductionRecipe unhashed = new ReproductionRecipe(
                stableId("j3-reproduction-recipe", original.receiptHash(), cause.assessmentHash()),
                exactScope.scopeHash(), original.receiptHash(), cause.assessmentHash(),
                targetTests, environmentHash, inputBundleHash, RUNNER_PROFILE,
                List.of(evidence), createdAt, NO_HASH);
        ReproductionRecipe exact = new ReproductionRecipe(
                unhashed.recipeId(), unhashed.scopeHash(), unhashed.originalRunReceiptHash(),
                unhashed.rootCauseAssessmentHash(), unhashed.targetTestIds(),
                unhashed.environmentHash(), unhashed.inputBundleHash(), unhashed.runnerProfile(),
                unhashed.evidence(), unhashed.createdAt(),
                DefectJourneyHashing.reproductionRecipeHash(unhashed));
        return Mono.just(Optional.of(exact));
    }

    private static Instant later(Instant candidate, Instant floor) {
        return candidate.isBefore(floor) ? floor : candidate;
    }

    private static UUID stableId(String namespace, Object... values) {
        StringBuilder text = new StringBuilder(namespace);
        for (Object value : values) text.append(':').append(value);
        return UUID.nameUUIDFromBytes(text.toString().getBytes(StandardCharsets.UTF_8));
    }
}
