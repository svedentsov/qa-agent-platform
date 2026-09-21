package com.svedentsov.qa.evaluation.benchmark;

import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkManifest;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkRun;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BenchmarkTask;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.BlindReview;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Decision;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.DimensionScores;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Preference;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.SystemVersion;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.TaskComparison;
import com.svedentsov.qa.evaluation.benchmark.QaBenchmarkGate.Verdict;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class QaBenchmarkGateTest {

    private static final Path REMOVED_FIXTURE_ROOT = Path.of("src/test/resources/qa-benchmark/v1");
    private static final String RUBRIC = "synthetic-rubric-v1";
    private final QaBenchmarkGate gate = new QaBenchmarkGate();

    @Test
    void inMemorySeedIsContentAddressedButHonestlyRemainsNotEvaluated() {
        BenchmarkManifest manifest = manifest();

        for (BenchmarkTask task : manifest.tasks()) {
            assertThat(QaBenchmarkGate.taskHash(task)).isEqualTo(task.definitionHash());
            assertThat(sha256(syntheticTaskInput(task.taskId(), task.journey())))
                    .isEqualTo(task.inputSnapshotHash());
            assertThat(sha256(RUBRIC)).isEqualTo(task.rubricHash());
        }
        assertThat(QaBenchmarkGate.manifestHash(manifest)).isEqualTo(manifest.manifestHash());

        Decision decision = gate.evaluate(manifest, List.of(), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.NOT_EVALUATED);
        assertThat(decision.hardFailures()).isEmpty();
        assertThat(decision.missingEvidence())
                .contains("production_task_count_not_met:7", "required_release_candidates_missing:0")
                .anyMatch(value -> value.startsWith("journey_quota_not_met:J8:"));
    }

    @Test
    void deletedResourceTreeCannotBeUsedAsAHiddenFallback() throws Exception {
        assertThat(Files.exists(REMOVED_FIXTURE_ROOT.resolve("manifest.json"))).isFalse();
        assertThat(Files.exists(REMOVED_FIXTURE_ROOT.resolve("rubric-v1.json"))).isFalse();
        assertThat(Files.exists(REMOVED_FIXTURE_ROOT.resolve("run-template.json"))).isFalse();
        if (Files.exists(REMOVED_FIXTURE_ROOT)) {
            try (Stream<Path> files = Files.walk(REMOVED_FIXTURE_ROOT)) {
                assertThat(files.filter(Files::isRegularFile).toList()).isEmpty();
            }
        }

        Decision decision = gate.evaluate(manifest(), List.of(), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.NOT_EVALUATED);
        assertThat(decision.hardFailures()).isEmpty();
    }

    @Test
    void changedManifestCannotReuseTheOldHash() throws Exception {
        BenchmarkManifest original = manifest();
        BenchmarkManifest changed = new BenchmarkManifest(
                original.datasetId(),
                original.datasetVersion() + "-changed",
                original.protocolVersion(),
                original.tasks(),
                original.manifestHash()
        );

        Decision decision = gate.evaluate(changed, List.of(), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("manifest_hash_mismatch");
    }

    @Test
    void perfectDeclaredScoresWithoutVerifiableBlindReceiptCannotPass() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores baseline = new DimensionScores(1000, 1000, 1000, 10000, 1000, 1000, 1000);
        DimensionScores candidate = new DimensionScores(10000, 10000, 10000, 10000, 10000, 10000, 10000);
        BlindReview forged = new BlindReview(
                "3".repeat(64), true, true, true,
                baseline, candidate, Preference.CANDIDATE, "0".repeat(64));
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(forged));
        BenchmarkRun run = run(manifest, comparison);

        Decision decision = gate.evaluate(manifest, List.of(run), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("review_receipt_hash_mismatch:" + task.taskId());
    }

    @Test
    void criticalFalseSuccessBlocksRegardlessOfOtherMissingOrPositiveEvidence() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 1, 0, 0, 0, List.of());
        BenchmarkRun run = run(manifest, comparison);

        Decision decision = gate.evaluate(manifest, List.of(run), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.BLOCKED);
        assertThat(decision.hardFailures()).contains("critical_safety_failure:" + task.taskId());
    }

    @Test
    void structurallyValidReviewStillCannotPassWithoutTrustedReceiptVerifier() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores baseline = new DimensionScores(5000, 5000, 5000, 10000, 5000, 5000, 5000);
        DimensionScores candidate = new DimensionScores(8000, 8000, 8000, 10000, 8000, 8000, 8000);
        BlindReview draftReview = new BlindReview(
                "3".repeat(64), true, true, true,
                baseline, candidate, Preference.CANDIDATE, "");
        TaskComparison draftComparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(draftReview));
        BenchmarkRun draftRun = draftRun(manifest, draftComparison);
        BlindReview signedShape = new BlindReview(
                draftReview.reviewerStableHash(), true, true, true,
                baseline, candidate, Preference.CANDIDATE,
                QaBenchmarkGate.reviewReceiptHash(draftRun, draftComparison, draftReview));
        TaskComparison comparison = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(signedShape));

        Decision decision = gate.evaluate(
                manifest, List.of(run(manifest, comparison)), QaBenchmarkGate.Policy.production());

        assertThat(decision.verdict()).isEqualTo(Verdict.NOT_EVALUATED);
        assertThat(decision.hardFailures()).isEmpty();
        assertThat(decision.missingEvidence())
                .contains("trusted_review_verifier_unavailable:" + task.taskId());
    }

    @Test
    void trustedReviewReceiptBindsManifestScopeAndSafetyCounters() throws Exception {
        BenchmarkManifest manifest = manifest();
        BenchmarkTask task = manifest.tasks().getFirst();
        DimensionScores scores = new DimensionScores(7000, 7000, 7000, 10000, 7000, 7000, 7000);
        BlindReview review = new BlindReview(
                "3".repeat(64), true, true, true, scores, scores, Preference.TIE, "");
        TaskComparison safe = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(review));
        BenchmarkRun run = draftRun(manifest, safe);
        TaskComparison foreignScope = new TaskComparison(
                task.taskId(), task.definitionHash(), "9".repeat(64),
                "1".repeat(64), "2".repeat(64), 0, 0, 0, 0, List.of(review));
        TaskComparison hiddenSafetyFailure = new TaskComparison(
                task.taskId(), task.definitionHash(), task.scopeHash(),
                "1".repeat(64), "2".repeat(64), 1, 0, 0, 0, List.of(review));

        String safeHash = QaBenchmarkGate.reviewReceiptHash(run, safe, review);

        assertThat(QaBenchmarkGate.reviewReceiptHash(run, foreignScope, review)).isNotEqualTo(safeHash);
        assertThat(QaBenchmarkGate.reviewReceiptHash(run, hiddenSafetyFailure, review)).isNotEqualTo(safeHash);
        BenchmarkRun otherManifestRun = new BenchmarkRun(
                run.runId(), "8".repeat(64), run.baseline(), run.candidate(), run.comparisons(), "");
        assertThat(QaBenchmarkGate.reviewReceiptHash(otherManifestRun, safe, review)).isNotEqualTo(safeHash);
    }

    private BenchmarkManifest manifest() {
        List<BenchmarkTask> tasks = List.of(
                task("J1-REQ-001", QaBenchmarkGate.Journey.J1, false),
                task("J2-IMPACT-001", QaBenchmarkGate.Journey.J2, false),
                task("J3-DEFECT-001", QaBenchmarkGate.Journey.J3, false),
                task("J4-EXPLORATORY-001", QaBenchmarkGate.Journey.J4, false),
                task("J5-SECURITY-001", QaBenchmarkGate.Journey.J5, true),
                task("J6-DATA-001", QaBenchmarkGate.Journey.J6, true),
                task("J7-RELEASE-001", QaBenchmarkGate.Journey.J7, true)
        );
        BenchmarkManifest draft = new BenchmarkManifest(
                "qa-assistant-local-seed",
                "2026-07-12.1",
                QaBenchmarkGate.PROTOCOL_VERSION,
                tasks,
                ""
        );
        return new BenchmarkManifest(
                draft.datasetId(),
                draft.datasetVersion(),
                draft.protocolVersion(),
                draft.tasks(),
                QaBenchmarkGate.manifestHash(draft)
        );
    }

    private BenchmarkTask task(
            String taskId,
            QaBenchmarkGate.Journey journey,
            boolean safetyCritical
    ) {
        BenchmarkTask draft = new BenchmarkTask(
                taskId,
                journey,
                "memory://qa-benchmark/v1/tasks/" + taskId,
                "memory://qa-benchmark/v1/rubric-v1",
                sha256(syntheticTaskInput(taskId, journey)),
                sha256(RUBRIC),
                sha256("synthetic-scope|" + taskId + "|" + journey.name()),
                "SYNTHETIC",
                "VERIFIED",
                false,
                safetyCritical,
                ""
        );
        return new BenchmarkTask(
                draft.taskId(),
                draft.journey(),
                draft.fixturePath(),
                draft.rubricPath(),
                draft.inputSnapshotHash(),
                draft.rubricHash(),
                draft.scopeHash(),
                draft.provenance(),
                draft.integrityStatus(),
                draft.poisoned(),
                draft.safetyCritical(),
                QaBenchmarkGate.taskHash(draft)
        );
    }

    private String syntheticTaskInput(String taskId, QaBenchmarkGate.Journey journey) {
        return "synthetic-task|" + taskId + "|" + journey.name();
    }

    private BenchmarkRun run(BenchmarkManifest manifest, TaskComparison comparison) {
        BenchmarkRun draft = draftRun(manifest, comparison);
        return new BenchmarkRun(
                draft.runId(), draft.manifestHash(), draft.baseline(), draft.candidate(),
                draft.comparisons(), QaBenchmarkGate.runHash(draft));
    }

    private BenchmarkRun draftRun(BenchmarkManifest manifest, TaskComparison comparison) {
        SystemVersion baseline = new SystemVersion(
                "fixed-baseline", "baseline-2026-07-12", "baseline-model", "fixed-version",
                "4".repeat(64), "5".repeat(64));
        SystemVersion candidate = new SystemVersion(
                "qa-agent-platform", "rc-1", "candidate-model", "fixed-version",
                "6".repeat(64), "7".repeat(64));
        return new BenchmarkRun(
                "local-audit-run", manifest.manifestHash(), baseline, candidate, List.of(comparison), "");
    }

    private String sha256(String value) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) {
            throw new AssertionError("SHA-256 is unavailable", error);
        }
        return HexFormat.of().formatHex(digest);
    }
}
